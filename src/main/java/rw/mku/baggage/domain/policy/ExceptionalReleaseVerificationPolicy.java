package rw.mku.baggage.domain.policy;

import java.util.List;

/**
 * Supervisor-signed release path, used when the standard checks cannot be met.
 *
 * <p>This policy <em>decorates</em> the standard one rather than replacing it: it first asks the
 * delegate, and only where the delegate escalates does it consider the supervisor approval.
 * A refusal from the delegate — a case that is not even ready for release — stays a refusal, so
 * no signature can override the state machine.</p>
 *
 * <p>Three conditions must all hold for the exception to be accepted: an approval exists, it is
 * still inside its validity window, and it names a reason (guaranteed by
 * {@link SupervisorApproval}'s own invariants). Anything else falls back to the delegate's
 * escalation, which the service turns into a {@code RELEASE_REFUSED} error.</p>
 */
public final class ExceptionalReleaseVerificationPolicy implements ReleaseVerificationPolicy {

    private final ReleaseVerificationPolicy delegate;

    public ExceptionalReleaseVerificationPolicy() {
        this(new StandardReleaseVerificationPolicy());
    }

    public ExceptionalReleaseVerificationPolicy(ReleaseVerificationPolicy delegate) {
        this.delegate = delegate;
    }

    @Override
    public ReleaseDecision verify(ReleaseRequest request) {
        ReleaseDecision base = delegate.verify(request);

        // Exhaustive over the sealed hierarchy: the compiler rejects an unhandled outcome.
        return switch (base) {
            case ReleaseDecision.Approved approved -> approved;
            case ReleaseDecision.Refused refused -> refused;
            case ReleaseDecision.RequiresSupervisorApproval escalation ->
                    request.supervisorApproval()
                            .filter(approval -> approval.isValidAt(request.at()))
                            .<ReleaseDecision>map(approval -> new ReleaseDecision.Approved(
                                    List.of("SUPERVISOR_OVERRIDE:" + approval.supervisorName())))
                            .orElse(escalation);
        };
    }

    @Override
    public String name() {
        return "supervisor-override";
    }
}
