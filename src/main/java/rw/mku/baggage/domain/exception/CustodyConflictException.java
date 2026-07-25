package rw.mku.baggage.domain.exception;

/**
 * Raised when two custody or release operations race for the same bag and this one lost.
 *
 * <p>The winner is decided by the database (row lock plus optimistic version check), not by
 * application-level synchronisation, so the guarantee holds across the Swing desktop, every TCP
 * scanner client and the dashboard, even in separate JVMs.</p>
 */
public class CustodyConflictException extends DomainException {

    private final String caseReference;

    public CustodyConflictException(String caseReference, String detail) {
        super("CUSTODY_CONFLICT",
                "Custody of case %s changed concurrently: %s".formatted(caseReference, detail));
        this.caseReference = caseReference;
    }

    public String caseReference() {
        return caseReference;
    }
}
