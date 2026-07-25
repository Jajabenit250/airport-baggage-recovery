package rw.mku.baggage.net.server;

import rw.mku.baggage.application.security.Session;
import rw.mku.baggage.net.protocol.ErrorCode;
import rw.mku.baggage.net.protocol.ProtocolException;

import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Per-connection state for one scanner or courier terminal.
 *
 * <p>Confined to the single virtual thread that owns the connection, so the mutable fields need
 * no synchronisation — except the counters, which the server's status view reads from another
 * thread and which are therefore atomic.</p>
 *
 * <p>Device identity and session are kept separate. A device stays the same across
 * sign-ins as shifts change, and the audit trail needs to answer both "which handheld" and
 * "which person".</p>
 */
public final class ConnectionState {

    private final String connectionId;
    private final String remoteAddress;
    private final Instant openedAt;
    private final AtomicLong requestsHandled = new AtomicLong();
    private final AtomicLong errorsReturned = new AtomicLong();

    private String deviceId;
    private String clientVersion;
    private Session session;
    private volatile Instant lastActivity;

    public ConnectionState(String connectionId, String remoteAddress, Instant openedAt) {
        this.connectionId = connectionId;
        this.remoteAddress = remoteAddress;
        this.openedAt = openedAt;
        this.lastActivity = openedAt;
    }

    public String connectionId() {
        return connectionId;
    }

    public String remoteAddress() {
        return remoteAddress;
    }

    public Instant openedAt() {
        return openedAt;
    }

    public Instant lastActivity() {
        return lastActivity;
    }

    public void touch(Instant now) {
        this.lastActivity = now;
        requestsHandled.incrementAndGet();
    }

    public void recordError() {
        errorsReturned.incrementAndGet();
    }

    public long requestsHandled() {
        return requestsHandled.get();
    }

    public long errorsReturned() {
        return errorsReturned.get();
    }

    // ------------------------------------------------------------------ handshake

    public void completeHandshake(String deviceId, String clientVersion) {
        this.deviceId = deviceId;
        this.clientVersion = clientVersion;
    }

    public boolean hasHandshaked() {
        return deviceId != null;
    }

    public Optional<String> deviceId() {
        return Optional.ofNullable(deviceId);
    }

    public String requireDeviceId() {
        return deviceId().orElseThrow(() -> new ProtocolException(ErrorCode.MISSING_FIELD,
                "Send HELLO with a device id before any other request"));
    }

    public Optional<String> clientVersion() {
        return Optional.ofNullable(clientVersion);
    }

    // ------------------------------------------------------------------ session

    public void authenticated(Session session) {
        this.session = session;
    }

    public Optional<Session> session() {
        return Optional.ofNullable(session);
    }

    public boolean isAuthenticated() {
        return session != null;
    }

    /**
     * The authenticated session, or a defined protocol error.
     *
     * @throws ProtocolException {@link ErrorCode#NOT_AUTHENTICATED} when no AUTH has succeeded
     */
    public Session requireSession() {
        if (session == null) {
            throw new ProtocolException(ErrorCode.NOT_AUTHENTICATED,
                    "Authenticate with AUTH before submitting operational messages");
        }
        return session;
    }

    /** Drops the session after expiry or an explicit sign-out; the connection stays open. */
    public void clearSession() {
        this.session = null;
    }

    /** Label used in log lines: device and user, never the session token. */
    public String describe() {
        return "%s device=%s user=%s from=%s".formatted(connectionId,
                deviceId == null ? "?" : deviceId,
                session == null ? "anonymous" : session.username(),
                remoteAddress);
    }

    @Override
    public String toString() {
        return describe();
    }
}
