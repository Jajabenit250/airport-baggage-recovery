package rw.mku.baggage.net.protocol;

import java.util.Optional;

/**
 * A protocol-level failure carrying the {@link ErrorCode} to send back.
 *
 * <p>The message is written for an operator reading a scanner screen or a log line, and it never
 * echoes the offending payload back verbatim: a malformed frame may be hostile, and reflecting
 * its contents into a reply or a log is how injection gets a second chance.</p>
 */
public class ProtocolException extends RuntimeException {

    private final ErrorCode errorCode;
    private final String requestId;

    public ProtocolException(ErrorCode errorCode, String message) {
        this(errorCode, message, null);
    }

    public ProtocolException(ErrorCode errorCode, String message, String requestId) {
        super(message);
        this.errorCode = errorCode;
        this.requestId = requestId;
    }

    public ProtocolException(ErrorCode errorCode, String message, String requestId, Throwable cause) {
        super(message, cause);
        this.errorCode = errorCode;
        this.requestId = requestId;
    }

    public ErrorCode errorCode() {
        return errorCode;
    }

    /** Request id the failure relates to, absent when the frame was unreadable. */
    public Optional<String> requestId() {
        return Optional.ofNullable(requestId);
    }

    public boolean fatalToConnection() {
        return errorCode.fatalToConnection();
    }
}
