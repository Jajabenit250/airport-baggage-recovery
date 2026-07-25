package rw.mku.baggage.application;

import rw.mku.baggage.application.security.PasswordHasher;
import rw.mku.baggage.application.security.Session;
import rw.mku.baggage.domain.Permission;
import rw.mku.baggage.domain.Role;
import rw.mku.baggage.domain.exception.AuthenticationException;
import rw.mku.baggage.domain.exception.AuthorizationException;
import rw.mku.baggage.domain.exception.EntityNotFoundException;
import rw.mku.baggage.domain.exception.ValidationException;
import rw.mku.baggage.domain.model.PasswordHash;
import rw.mku.baggage.domain.model.User;
import rw.mku.baggage.domain.repository.UserRepository;
import rw.mku.baggage.infrastructure.persistence.Database;
import rw.mku.baggage.infrastructure.security.LoginThrottle;
import rw.mku.baggage.infrastructure.security.SessionManager;

import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.logging.Logger;

/**
 * Authentication, session issue and account administration.
 *
 * <p>Every front end funnels through here: the Swing login dialog, the servlet login form and
 * the TCP {@code AUTH} frame all call {@link #login}. One implementation means one place where
 * throttling, hash upgrades and audit logging are applied, and no path that quietly skips
 * them.</p>
 */
public final class AuthenticationService {

    private static final Logger LOG = Logger.getLogger(AuthenticationService.class.getName());

    /**
     * Verifier used when the username does not exist. Verifying it anyway keeps the response
     * time for "no such user" close to that of "wrong password", so an attacker cannot
     * enumerate accounts with a stopwatch.
     */
    private static final char[] TIMING_DECOY = "timing-equalisation-decoy".toCharArray();

    private final Database database;
    private final UserRepository users;
    private final PasswordHasher hasher;
    private final SessionManager sessions;
    private final LoginThrottle throttle;
    private final AuditTrail audit;
    private final PasswordHash decoyHash;

    public AuthenticationService(Database database, UserRepository users, PasswordHasher hasher,
                                 SessionManager sessions, LoginThrottle throttle, AuditTrail audit) {
        this.database = database;
        this.users = users;
        this.hasher = hasher;
        this.sessions = sessions;
        this.throttle = throttle;
        this.audit = audit;
        this.decoyHash = hasher.hash(TIMING_DECOY);
    }

    // ------------------------------------------------------------------ login

    /**
     * Authenticates a user and opens a session.
     *
     * @param password cleared by this method before it returns, on every path
     * @throws AuthenticationException with a uniform message for any credential failure
     */
    public Session login(String username, char[] password, String clientInfo) {
        Instant now = Instant.now();
        String normalised = username == null ? "" : username.trim().toLowerCase(java.util.Locale.ROOT);
        try {
            Optional<Duration> lockout = throttle.lockedFor(normalised, now);
            if (lockout.isPresent()) {
                audit.recordDenied(null, normalised, "LOGIN_BLOCKED", "USER", normalised,
                        "account temporarily locked");
                throw new AuthenticationException(
                        "Too many failed attempts. Try again in %d minute(s)."
                                .formatted(Math.max(1, lockout.get().toMinutes())));
            }

            Optional<User> found = database.readOnly(c -> users.findByUsername(normalised));

            // Always run one verification, even for an unknown user, to equalise timing.
            User user = found.orElse(null);
            boolean passwordOk = hasher.matches(password,
                    user == null ? decoyHash : user.passwordHash());

            if (user == null || !passwordOk || !user.active()) {
                boolean nowLocked = throttle.recordFailure(normalised, now);
                String reason = user == null ? "unknown username"
                        : !user.active() ? "account disabled" : "wrong password";
                LOG.info(() -> "Failed login for '" + normalised + "' (" + reason + ")");
                database.runInTransaction(c -> audit.recordDenied(
                        user == null ? null : user.id(), normalised, "LOGIN_FAILED",
                        "USER", normalised, reason + (nowLocked ? "; account now locked" : "")));
                throw new AuthenticationException();
            }

            throttle.recordSuccess(normalised);
            User authenticated = upgradeHashIfNeeded(user, password, now);

            Session session = sessions.open(authenticated, clientInfo, now);
            database.runInTransaction(c -> {
                users.touchLastLogin(authenticated.id(), now);
                audit.recordSuccess(authenticated.id(), authenticated.username(), "LOGIN_SUCCESS",
                        "USER", authenticated.username(), "client=" + clientInfo);
            });
            LOG.info(() -> "User " + authenticated.username() + " signed in from " + clientInfo);
            return session;
        } finally {
            // The caller's array is wiped whatever happened, so a password cannot linger in the
            // heap of a long-running desktop client.
            if (password != null) {
                Arrays.fill(password, '\0');
            }
        }
    }

    /** Re-hashes transparently when the stored work factor is below the current policy. */
    private User upgradeHashIfNeeded(User user, char[] password, Instant now) {
        if (!hasher.needsUpgrade(user.passwordHash())) {
            return user;
        }
        try {
            User upgraded = user.withPasswordHash(hasher.hash(password)).withLastLogin(now);
            database.runInTransaction(c -> {
                users.save(upgraded);
                audit.recordSuccess(user.id(), user.username(), "PASSWORD_HASH_UPGRADED",
                        "USER", user.username(), "work factor raised to current policy");
            });
            LOG.info(() -> "Password hash upgraded for " + user.username());
            return upgraded;
        } catch (RuntimeException e) {
            // An upgrade failure must not block a valid sign-in.
            LOG.warning(() -> "Password hash upgrade failed for " + user.username() + ": " + e);
            return user;
        }
    }

    public void logout(String token) {
        sessions.peek(token, Instant.now()).ifPresent(session ->
                database.runInTransaction(c -> audit.recordSuccess(session.userId(),
                        session.username(), "LOGOUT", "USER", session.username(), null)));
        sessions.close(token);
    }

    public Optional<Session> validate(String token) {
        return sessions.validate(token, Instant.now());
    }

    /** Validates a token or refuses; used at every request boundary. */
    public Session requireSession(String token) {
        return validate(token).orElseThrow(
                () -> new AuthorizationException("Session is missing, expired or invalid"));
    }

    public Session requireSession(String token, Permission permission) {
        Session session = requireSession(token);
        session.require(permission);
        return session;
    }

    // ------------------------------------------------------------------ administration

    /** Creates an account. Requires {@link Permission#USER_MANAGE}. */
    public User createUser(Session actor, String username, String fullName, Role role, char[] password) {
        actor.require(Permission.USER_MANAGE);
        requirePasswordStrength(password);
        try {
            User created = User.newAccount(username, fullName, role, hasher.hash(password));
            return database.inTransaction(c -> {
                if (users.findByUsername(created.username()).isPresent()) {
                    throw ValidationException.of("username", "is already in use");
                }
                User saved = users.save(created);
                audit.recordSuccess(actor.userId(), actor.username(), "USER_CREATED",
                        "USER", saved.username(), "role=" + role);
                return saved;
            });
        } finally {
            Arrays.fill(password, '\0');
        }
    }

    /** Changes the caller's own password after re-verifying the current one. */
    public void changeOwnPassword(Session actor, char[] currentPassword, char[] newPassword) {
        try {
            requirePasswordStrength(newPassword);
            User user = database.readOnly(c -> users.findById(actor.userId()))
                    .orElseThrow(() -> new EntityNotFoundException("User", actor.userId()));
            if (!hasher.matches(currentPassword, user.passwordHash())) {
                database.runInTransaction(c -> audit.recordDenied(user.id(), user.username(),
                        "PASSWORD_CHANGE_DENIED", "USER", user.username(), "current password wrong"));
                throw new AuthenticationException("Current password is incorrect");
            }
            User updated = user.withPasswordHash(hasher.hash(newPassword));
            database.runInTransaction(c -> {
                users.save(updated);
                audit.recordSuccess(user.id(), user.username(), "PASSWORD_CHANGED",
                        "USER", user.username(), null);
            });
            // Every other session of this user is invalidated: a password change is how you
            // respond to a suspected compromise, so old sessions must not survive it.
            sessions.closeAllForUser(user.id());
        } finally {
            Arrays.fill(currentPassword, '\0');
            Arrays.fill(newPassword, '\0');
        }
    }

    /** Enables or disables an account. Requires {@link Permission#USER_MANAGE}. */
    public User setAccountActive(Session actor, long userId, boolean active) {
        actor.require(Permission.USER_MANAGE);
        User updated = database.inTransaction(c -> {
            User user = users.findById(userId)
                    .orElseThrow(() -> new EntityNotFoundException("User", userId));
            User changed = user.withActive(active);
            users.save(changed);
            audit.recordSuccess(actor.userId(), actor.username(),
                    active ? "USER_ENABLED" : "USER_DISABLED", "USER", user.username(), null);
            return changed;
        });
        if (!active) {
            sessions.closeAllForUser(userId);
        } else {
            sessions.refreshUser(updated);
        }
        return updated;
    }

    public List<User> listUsers(Session actor) {
        actor.require(Permission.USER_MANAGE);
        return database.readOnly(c -> users.findAll());
    }

    public List<User> listByRole(Role role) {
        return database.readOnly(c -> users.findByRole(role));
    }

    public Optional<User> findById(long userId) {
        return database.readOnly(c -> users.findById(userId));
    }

    public SessionManager sessionManager() {
        return sessions;
    }

    private static void requirePasswordStrength(char[] password) {
        if (password == null || password.length < 10) {
            throw ValidationException.of("password", "must be at least 10 characters");
        }
        boolean hasLetter = false;
        boolean hasDigit = false;
        for (char c : password) {
            hasLetter |= Character.isLetter(c);
            hasDigit |= Character.isDigit(c);
        }
        if (!hasLetter || !hasDigit) {
            throw ValidationException.of("password", "must contain both letters and digits");
        }
    }
}
