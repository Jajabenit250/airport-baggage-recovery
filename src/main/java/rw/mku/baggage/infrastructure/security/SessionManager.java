package rw.mku.baggage.infrastructure.security;

import rw.mku.baggage.application.security.Session;
import rw.mku.baggage.domain.model.User;
import rw.mku.baggage.infrastructure.config.AppConfig;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

/**
 * In-memory session store shared by the TCP server and the servlet dashboard.
 *
 * <p>Tokens are 256 bits of {@link SecureRandom} output, url-safe Base64 encoded. That is far
 * beyond guessing range and, importantly, carries no user data — a token cannot be decoded into
 * a username or a role, so a leaked token reveals nothing on its own.</p>
 *
 * <p>Expiry is enforced on read rather than by a background sweeper, so a session is never
 * usable past its deadline even if a sweep is late; a bounded opportunistic sweep runs alongside
 * to stop the map growing without limit. Concurrency is handled by {@link ConcurrentHashMap}
 * because TCP handler threads and servlet request threads touch it simultaneously.</p>
 */
public final class SessionManager {

    private static final Logger LOG = Logger.getLogger(SessionManager.class.getName());
    private static final int TOKEN_BYTES = 32;

    private final Map<String, Session> sessions = new ConcurrentHashMap<>();
    private final SecureRandom random = new SecureRandom();
    private final Duration idleTimeout;
    private final Duration absoluteTimeout;
    private final int maxSessions;

    public SessionManager(Duration idleTimeout, Duration absoluteTimeout, int maxSessions) {
        if (idleTimeout.isNegative() || idleTimeout.isZero()) {
            throw new IllegalArgumentException("idleTimeout must be positive");
        }
        if (absoluteTimeout.compareTo(idleTimeout) < 0) {
            throw new IllegalArgumentException("absoluteTimeout must be at least the idle timeout");
        }
        this.idleTimeout = idleTimeout;
        this.absoluteTimeout = absoluteTimeout;
        this.maxSessions = Math.max(16, maxSessions);
    }

    public static SessionManager from(AppConfig config) {
        return new SessionManager(
                config.getDuration("security.session.idle", Duration.ofMinutes(20)),
                config.getDuration("security.session.absolute", Duration.ofHours(8)),
                config.getInt("security.session.max", 500, 16, 100_000));
    }

    /** Creates a session for a freshly authenticated user. */
    public Session open(User user, String clientInfo, Instant now) {
        if (user.id() == null) {
            throw new IllegalArgumentException("Cannot open a session for an unsaved user");
        }
        purgeExpired(now);
        if (sessions.size() >= maxSessions) {
            // Refuse rather than evict: silently dropping someone else's session mid-transfer
            // is worse than telling this client to try again.
            throw new IllegalStateException("Session limit reached, try again shortly");
        }
        byte[] raw = new byte[TOKEN_BYTES];
        random.nextBytes(raw);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);

        Session session = new Session(token, user, clientInfo, now, now,
                now.plus(idleTimeout), now.plus(absoluteTimeout));
        sessions.put(token, session);
        LOG.fine(() -> "Session opened for " + user.username() + " via " + clientInfo);
        return session;
    }

    /**
     * Validates a token and slides the idle deadline forward.
     *
     * @return the refreshed session, or empty when the token is unknown, expired or disabled
     */
    public Optional<Session> validate(String token, Instant now) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        Session existing = sessions.get(token);
        if (existing == null) {
            return Optional.empty();
        }
        if (!existing.isValidAt(now)) {
            sessions.remove(token);
            LOG.fine(() -> "Session for " + existing.username() + " rejected as expired or disabled");
            return Optional.empty();
        }
        Session refreshed = existing.touched(now, idleTimeout);
        sessions.put(token, refreshed);
        return Optional.of(refreshed);
    }

    /** Looks a session up without extending it — used by read-only status views. */
    public Optional<Session> peek(String token, Instant now) {
        return Optional.ofNullable(token)
                .map(sessions::get)
                .filter(s -> s.isValidAt(now));
    }

    public void close(String token) {
        if (token != null) {
            Optional.ofNullable(sessions.remove(token))
                    .ifPresent(s -> LOG.fine(() -> "Session closed for " + s.username()));
        }
    }

    /** Invalidates every session of a user, e.g. when the account is disabled or re-roled. */
    public int closeAllForUser(long userId) {
        List<String> tokens = sessions.entrySet().stream()
                .filter(e -> e.getValue().userId() == userId)
                .map(Map.Entry::getKey)
                .toList();
        tokens.forEach(sessions::remove);
        return tokens.size();
    }

    /** Refreshes the cached user inside live sessions after a role or status change. */
    public void refreshUser(User updated) {
        if (updated.id() == null) {
            return;
        }
        sessions.replaceAll((token, session) ->
                session.userId() == updated.id() ? session.withUser(updated) : session);
    }

    public int activeSessionCount(Instant now) {
        purgeExpired(now);
        return sessions.size();
    }

    /** Snapshot for the dashboard's "who is signed in" panel. Tokens are never exposed. */
    public List<Session> activeSessions(Instant now) {
        purgeExpired(now);
        return sessions.values().stream()
                .sorted(java.util.Comparator.comparing(Session::establishedAt).reversed())
                .toList();
    }

    private void purgeExpired(Instant now) {
        sessions.values().removeIf(session -> session.isExpiredAt(now));
    }

    public Duration idleTimeout() {
        return idleTimeout;
    }
}
