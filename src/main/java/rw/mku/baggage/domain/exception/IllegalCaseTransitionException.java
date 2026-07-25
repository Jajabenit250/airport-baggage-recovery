package rw.mku.baggage.domain.exception;

import rw.mku.baggage.domain.CaseStatus;

/**
 * Raised when a caller asks for a lifecycle move that the state machine forbids.
 *
 * <p>Thrown by the aggregate before the service opens a transaction, which is how the
 * "illegal transitions must not leave partial database changes" rule is satisfied structurally
 * rather than by careful rollback handling.</p>
 */
public class IllegalCaseTransitionException extends DomainException {

    private final CaseStatus from;
    private final CaseStatus to;

    public IllegalCaseTransitionException(CaseStatus from, CaseStatus to) {
        super("ILLEGAL_TRANSITION",
                "Cannot move case from %s to %s; allowed next states are %s"
                        .formatted(from, to, from.allowedTransitions()));
        this.from = from;
        this.to = to;
    }

    public CaseStatus from() {
        return from;
    }

    public CaseStatus to() {
        return to;
    }
}
