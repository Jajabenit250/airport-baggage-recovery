package rw.mku.baggage.infrastructure.security;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Per-account failed-login counter with a temporary lockout.
 *
 * <p>Rate limiting keyed on the username stops an online guessing run against one account, which
 * is the attack PBKDF2 alone does not prevent — a strong hash only slows an attacker who has
 * already stolen the database.</p>
 *
 * <p>The lockout is temporary rather than permanent on purpose: a permanent lock lets anyone
 * disable a colleague's account by typing a wrong password five times, turning a defence into a
 * denial-of-service vector.</p>
 */
public final class LoginThrottle {

    private final int maxAttempts;
    private final Duration lockoutDuration;
    private final Duration attemptWindow;
    private final Map<String, Attempts> byUsername = new ConcurrentHashMap<>();

    public LoginThrottle(int maxAttempts, Duration lockoutDuration, Duration attemptWindow) {
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("maxAttempts must be positive");
        }
        this.maxAttempts = maxAttempts;
        this.lockoutDuration = lockoutDuration;
        this.attemptWindow = attemptWindow;
    }

    public static LoginThrottle standard() {
        return new LoginThrottle(5, Duration.ofMinutes(10), Duration.ofMinutes(15));
    }

    /** How long the account stays locked, or empty when a login may be attempted now. */
    public Optional<Duration> lockedFor(String username, Instant now) {
        Attempts attempts = byUsername.get(key(username));
        if (attempts == null || attempts.lockedUntil == null) {
            return Optional.empty();
        }
        if (now.isAfter(attempts.lockedUntil)) {
            byUsername.remove(key(username));
            return Optional.empty();
        }
        return Optional.of(Duration.between(now, attempts.lockedUntil));
    }

    /** Records a failure and returns true when this failure triggered a lockout. */
    public boolean recordFailure(String username, Instant now) {
        Attempts attempts = byUsername.compute(key(username), (k, existing) -> {
            if (existing == null || now.isAfter(existing.firstFailure.plus(attemptWindow))) {
                return new Attempts(1, now, null);
            }
            int count = existing.count + 1;
            Instant lockedUntil = count >= maxAttempts ? now.plus(lockoutDuration) : existing.lockedUntil;
            return new Attempts(count, existing.firstFailure, lockedUntil);
        });
        return attempts.lockedUntil != null && now.isBefore(attempts.lockedUntil);
    }

    /** Clears the counter after a successful login. */
    public void recordSuccess(String username) {
        byUsername.remove(key(username));
    }

    public int failureCount(String username) {
        Attempts attempts = byUsername.get(key(username));
        return attempts == null ? 0 : attempts.count;
    }

    public void clear() {
        byUsername.clear();
    }

    private static String key(String username) {
        return username == null ? "" : username.trim().toLowerCase(java.util.Locale.ROOT);
    }

    private record Attempts(int count, Instant firstFailure, Instant lockedUntil) {
    }
}
