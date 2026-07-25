package rw.mku.baggage.net.protocol;

/**
 * Defined error reasons a server may return.
 *
 * <p>A closed set, not free text. A handheld scanner has to decide automatically whether to
 * retry, re-authenticate, or stop and show the operator a message, and it cannot make that
 * decision by matching English strings. {@link #retryable()} encodes that policy once, on the
 * wire contract, so every client implementation agrees.</p>
 */
public enum ErrorCode {

    /** Frame header unreadable, or payload not valid UTF-8. */
    BAD_FRAME(false, true),

    /** Declared length exceeds the negotiated maximum. */
    FRAME_TOO_LARGE(false, true),

    /** Protocol version in the request line is not supported. */
    BAD_VERSION(false, true),

    /** Well-formed frame, unknown message type. */
    UNKNOWN_TYPE(false, false),

    /** A required header is absent. */
    MISSING_FIELD(false, false),

    /** A header is present but malformed. */
    INVALID_FIELD(false, false),

    /** Request needs a session and none was presented. */
    NOT_AUTHENTICATED(false, false),

    /** Credentials rejected. */
    AUTH_FAILED(false, false),

    /** Session expired or was invalidated; the client should authenticate again. */
    SESSION_EXPIRED(false, false),

    /** Authenticated, but the role lacks the required permission. */
    NOT_AUTHORISED(false, false),

    /** Too many requests from this connection; back off and retry. */
    RATE_LIMITED(true, false),

    /** Business validation failed. */
    VALIDATION_FAILED(false, false),

    /** Requested lifecycle move is illegal for the case's current state. */
    ILLEGAL_TRANSITION(false, false),

    /** Another actor changed custody or released the bag first. */
    CUSTODY_CONFLICT(false, false),

    /** Referenced case, user or location does not exist. */
    NOT_FOUND(false, false),

    /** Release verification refused the handover. */
    RELEASE_REFUSED(false, false),

    /** Server-side fault; safe to retry the same request id. */
    INTERNAL_ERROR(true, false),

    /** Connection idle or read timed out. */
    TIMEOUT(true, true),

    /** Server is shutting down; reconnect later. */
    SHUTTING_DOWN(true, true);

    private final boolean retryable;
    private final boolean fatalToConnection;

    ErrorCode(boolean retryable, boolean fatalToConnection) {
        this.retryable = retryable;
        this.fatalToConnection = fatalToConnection;
    }

    /**
     * True when re-sending the identical request later may succeed.
     *
     * <p>Retrying is only safe because every mutating request carries an idempotency key: a
     * retry after an acknowledgement was lost returns the original result rather than acting
     * twice.</p>
     */
    public boolean retryable() {
        return retryable;
    }

    /**
     * True when the framing itself can no longer be trusted, so the connection must be closed.
     *
     * <p>After a length-prefix violation the stream position is unknown; continuing would parse
     * payload bytes as a header. Application-level errors leave framing intact and the
     * connection stays open.</p>
     */
    public boolean fatalToConnection() {
        return fatalToConnection;
    }
}
