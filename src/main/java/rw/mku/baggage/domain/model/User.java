package rw.mku.baggage.domain.model;

import rw.mku.baggage.domain.Permission;
import rw.mku.baggage.domain.Role;
import rw.mku.baggage.domain.exception.AuthorizationException;
import rw.mku.baggage.domain.exception.ValidationException;

import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * A staff account: agent, handler, courier, supervisor or administrator.
 *
 * <p>Authorisation is asked of the user object rather than tested with {@code if (role == ...)}
 * at call sites, so a permission change is a one-line edit in {@link Role} instead of a hunt
 * through services, servlets and TCP handlers.</p>
 *
 * @param id           surrogate key, null before persistence
 * @param username     unique login name
 * @param fullName     display name
 * @param role         assigned role
 * @param passwordHash encoded PBKDF2 verifier
 * @param active       false disables login without deleting the audit history
 * @param createdAt    account creation timestamp
 * @param lastLoginAt  last successful authentication, null when never used
 */
public record User(Long id,
                   String username,
                   String fullName,
                   Role role,
                   PasswordHash passwordHash,
                   boolean active,
                   Instant createdAt,
                   Instant lastLoginAt) {

    private static final Pattern USERNAME = Pattern.compile("^[a-z][a-z0-9._-]{2,31}$");

    public User {
        var errors = new ValidationException.Collector();
        username = username == null ? null : username.trim().toLowerCase(Locale.ROOT);
        fullName = fullName == null ? null : fullName.trim();

        errors.check(username != null && USERNAME.matcher(username).matches(),
                "username", "must be 3-32 lower-case letters, digits, dot, underscore or hyphen");
        errors.check(fullName != null && fullName.length() >= 2 && fullName.length() <= 80,
                "fullName", "must be 2-80 characters");
        errors.check(role != null, "role", "is required");
        errors.check(passwordHash != null, "passwordHash", "is required");
        errors.check(createdAt != null, "createdAt", "is required");
        errors.throwIfInvalid("User");
    }

    public static User newAccount(String username, String fullName, Role role, PasswordHash hash) {
        return new User(null, username, fullName, role, hash, true, Instant.now(), null);
    }

    public Optional<Long> identity() {
        return Optional.ofNullable(id);
    }

    public Optional<Instant> lastLogin() {
        return Optional.ofNullable(lastLoginAt);
    }

    public boolean can(Permission permission) {
        return active && role.has(permission);
    }

    /** Guard used by services: throws instead of returning false so callers cannot forget to check. */
    public void require(Permission permission) {
        if (!can(permission)) {
            throw new AuthorizationException(permission);
        }
    }

    public User withId(long assignedId) {
        return new User(assignedId, username, fullName, role, passwordHash, active, createdAt, lastLoginAt);
    }

    public User withLastLogin(Instant when) {
        return new User(id, username, fullName, role, passwordHash, active, createdAt, when);
    }

    public User withPasswordHash(PasswordHash newHash) {
        return new User(id, username, fullName, role, newHash, active, createdAt, lastLoginAt);
    }

    public User withActive(boolean nowActive) {
        return new User(id, username, fullName, role, passwordHash, nowActive, createdAt, lastLoginAt);
    }

    @Override
    public String toString() {
        return "User[id=%s, username=%s, role=%s, active=%s]".formatted(id, username, role, active);
    }
}
