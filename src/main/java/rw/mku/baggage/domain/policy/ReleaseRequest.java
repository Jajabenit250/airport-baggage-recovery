package rw.mku.baggage.domain.policy;

import rw.mku.baggage.domain.model.BaggageCase;

import java.time.Instant;
import java.util.Locale;
import java.util.Optional;

/**
 * Everything a {@link ReleaseVerificationPolicy} is allowed to look at when deciding whether a
 * bag may be handed over.
 *
 * <p>Passing one request object instead of six parameters keeps the policy interface stable:
 * adding a new piece of evidence later is a new component here, not a signature change that
 * breaks every implementation.</p>
 *
 * @param baggageCase        the case being released
 * @param presentedDocument  last characters of the ID the passenger showed, if any
 * @param presentedTagStub   claim-tag stub the passenger produced, if any
 * @param identityConfirmed  agent confirmed the passenger matches the case record
 * @param approval           supervisor signature for an exceptional release, if any
 * @param at                 evaluation time
 */
public record ReleaseRequest(BaggageCase baggageCase,
                             String presentedDocument,
                             String presentedTagStub,
                             boolean identityConfirmed,
                             SupervisorApproval approval,
                             Instant at) {

    public ReleaseRequest {
        presentedDocument = normalise(presentedDocument);
        presentedTagStub = normalise(presentedTagStub);
    }

    private static String normalise(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim().toUpperCase(Locale.ROOT);
        return trimmed.isEmpty() ? null : trimmed;
    }

    public Optional<String> document() {
        return Optional.ofNullable(presentedDocument);
    }

    public Optional<String> tagStub() {
        return Optional.ofNullable(presentedTagStub);
    }

    public Optional<SupervisorApproval> supervisorApproval() {
        return Optional.ofNullable(approval);
    }

    /** True when the shown document matches the one recorded at case registration. */
    public boolean documentMatches() {
        return baggageCase.passenger().verificationSuffix()
                .flatMap(expected -> document().map(expected::equals))
                .orElse(false);
    }

    /** True when the passenger's claim-tag stub matches the tail of the licence plate. */
    public boolean tagStubMatches() {
        return tagStub()
                .map(stub -> baggageCase.bagTag().value().endsWith(stub))
                .orElse(false);
    }
}
