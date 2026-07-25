package rw.mku.baggage.domain.exception;

/**
 * Raised when release verification fails or when an exceptional release was attempted without
 * the supervisor approval and reason the business rules demand.
 */
public class ReleaseNotPermittedException extends DomainException {

    private final String reason;

    public ReleaseNotPermittedException(String caseReference, String reason) {
        super("RELEASE_REFUSED", "Release of case %s refused: %s".formatted(caseReference, reason));
        this.reason = reason;
    }

    public String reason() {
        return reason;
    }
}
