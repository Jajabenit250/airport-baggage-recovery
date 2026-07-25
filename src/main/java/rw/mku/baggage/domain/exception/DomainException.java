package rw.mku.baggage.domain.exception;

/**
 * Base of every business-rule failure raised by the domain and application layers.
 *
 * <p>Each subclass carries a stable {@code errorCode}. The code is what crosses layer
 * boundaries: the TCP server maps it to a protocol {@code ERROR} reason, the servlet layer maps
 * it to an HTTP status, and the Swing client maps it to a dialog. Callers never parse messages,
 * so wording can change without breaking clients.</p>
 *
 * <p>These are unchecked on purpose. A rule violation is not something an intermediate layer can
 * meaningfully recover from, so it propagates to the boundary that knows how to present it,
 * rather than forcing {@code throws} noise through every method between here and there.</p>
 */
public abstract class DomainException extends RuntimeException {

    private final String errorCode;

    protected DomainException(String errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    protected DomainException(String errorCode, String message, Throwable cause) {
        super(message, cause);
        this.errorCode = errorCode;
    }

    public String errorCode() {
        return errorCode;
    }
}
