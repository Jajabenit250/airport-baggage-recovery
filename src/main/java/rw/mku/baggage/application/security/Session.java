package rw.mku.baggage.application.security;

import rw.mku.baggage.domain.Permission;
import rw.mku.baggage.domain.exception.AuthorizationException;
import rw.mku.baggage.domain.model.User;

import java.time.Instant;

/**
 * An authenticated session shared by all three front ends.
 *
 * <p>Holds two deadlines rather than one. {@code absoluteExpiry} caps the total lifetime so a
 * stolen token cannot be kept alive for ever by activity, while {@code idleExpiry} closes an
 * unattended desk terminal quickly. Both are checked on every request.</p>
 *
 * <p>{@link #toString()} never prints the token: session tokens are bearer credentials, and a
 * token in a log file is as good as a password.</p>
 *
 * @param token          opaque bearer token
 * @param user           authenticated account
 * @param clientInfo     short description of the client, e.g. {@code swing-desktop} or a device id
 * @param establishedAt  when the session was created
 * @param lastSeenAt     last request time, drives the idle deadline
 * @param idleExpiry     deadline if no further request arrives
 * @param absoluteExpiry hard deadline regardless of activity
 */
public record Session(String token,
                      User user,
                      String clientInfo,
                      Instant establishedAt,
                      Instant lastSeenAt,
                      Instant idleExpiry,
                      Instant absoluteExpiry) {

    public boolean isExpiredAt(Instant now) {
        return !now.isBefore(idleExpiry) || !now.isBefore(absoluteExpiry);
    }

    public boolean isValidAt(Instant now) {
        return !isExpiredAt(now) && user.active();
    }

    /** Refreshes the idle deadline. The absolute deadline is intentionally never extended. */
    public Session touched(Instant now, java.time.Duration idleTimeout) {
        return new Session(token, user, clientInfo, establishedAt, now,
                now.plus(idleTimeout), absoluteExpiry);
    }

    public Session withUser(User refreshed) {
        return new Session(token, refreshed, clientInfo, establishedAt, lastSeenAt,
                idleExpiry, absoluteExpiry);
    }

    public boolean can(Permission permission) {
        return user.can(permission);
    }

    /** Guard used at every boundary; throws so a caller cannot forget to check the result. */
    public void require(Permission permission) {
        if (!can(permission)) {
            throw new AuthorizationException(permission);
        }
    }

    public String username() {
        return user.username();
    }

    public long userId() {
        return user.id();
    }

    @Override
    public String toString() {
        return "Session[user=%s, client=%s, established=%s]"
                .formatted(user.username(), clientInfo, establishedAt);
    }
}
