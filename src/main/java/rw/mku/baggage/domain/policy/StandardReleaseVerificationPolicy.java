package rw.mku.baggage.domain.policy;

import java.util.ArrayList;
import java.util.List;

/**
 * Default desk workflow: the passenger must satisfy two of three checks — matching travel
 * document, matching claim-tag stub, and an agent's positive identity confirmation.
 *
 * <p>Anything weaker escalates to a supervisor rather than being refused outright, because in
 * practice a passenger whose documents were inside the missing bag is a normal case, not fraud.
 * The escalation lists exactly which checks failed so the supervisor signs with full context.</p>
 */
public final class StandardReleaseVerificationPolicy implements ReleaseVerificationPolicy {

    private static final int REQUIRED_CHECKS = 2;

    @Override
    public ReleaseDecision verify(ReleaseRequest request) {
        ReleaseDecision blocked = ReleaseVerificationPolicy.refuseIfNotReleasable(request);
        if (blocked != null) {
            return blocked;
        }

        List<String> passed = new ArrayList<>();
        List<String> missing = new ArrayList<>();

        record Check(String name, boolean satisfied) { }
        List<Check> checks = List.of(
                new Check("DOCUMENT_MATCH", request.documentMatches()),
                new Check("TAG_STUB_MATCH", request.tagStubMatches()),
                new Check("AGENT_IDENTITY_CONFIRMED", request.identityConfirmed()));

        for (Check check : checks) {
            if (check.satisfied()) {
                passed.add(check.name());
            } else {
                missing.add(check.name());
            }
        }

        if (passed.size() >= REQUIRED_CHECKS) {
            return new ReleaseDecision.Approved(passed);
        }
        return new ReleaseDecision.RequiresSupervisorApproval(missing);
    }

    @Override
    public String name() {
        return "standard-two-of-three";
    }
}
