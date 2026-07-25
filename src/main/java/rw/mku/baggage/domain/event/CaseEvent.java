package rw.mku.baggage.domain.event;

import rw.mku.baggage.domain.CaseStatus;
import rw.mku.baggage.domain.model.BaggageCase;
import rw.mku.baggage.domain.model.CaseReference;
import rw.mku.baggage.domain.model.CustodyTransfer;
import rw.mku.baggage.domain.model.ScanEvent;

import java.time.Instant;

/**
 * Something that happened to a case, published after the transaction that caused it commits.
 *
 * <p>Sealed so subscribers can pattern-match exhaustively, and published post-commit so a
 * listener can never react to a change that later rolls back — an SMS saying "your bag is ready"
 * cannot be un-sent.</p>
 */
public sealed interface CaseEvent {

    CaseReference caseReference();

    Instant at();

    /** Short label used in log lines and the dashboard activity feed. */
    default String label() {
        return getClass().getSimpleName();
    }

    record CaseRegistered(BaggageCase baggageCase, String byUser, Instant at) implements CaseEvent {
        @Override
        public CaseReference caseReference() {
            return baggageCase.reference();
        }
    }

    record CaseStatusChanged(BaggageCase baggageCase, CaseStatus from, CaseStatus to,
                             String byUser, Instant at) implements CaseEvent {
        @Override
        public CaseReference caseReference() {
            return baggageCase.reference();
        }
    }

    record CustodyChanged(BaggageCase baggageCase, CustodyTransfer transfer,
                          Instant at) implements CaseEvent {
        @Override
        public CaseReference caseReference() {
            return baggageCase.reference();
        }
    }

    record ScanRecorded(ScanEvent scan, boolean matchedToCase, Instant at) implements CaseEvent {
        @Override
        public CaseReference caseReference() {
            return scan.caseReference();
        }
    }

    record CaseReleased(BaggageCase baggageCase, String decision, String byUser,
                        Instant at) implements CaseEvent {
        @Override
        public CaseReference caseReference() {
            return baggageCase.reference();
        }
    }

    record ReleaseEscalated(BaggageCase baggageCase, String missingChecks, String byUser,
                            Instant at) implements CaseEvent {
        @Override
        public CaseReference caseReference() {
            return baggageCase.reference();
        }
    }
}
