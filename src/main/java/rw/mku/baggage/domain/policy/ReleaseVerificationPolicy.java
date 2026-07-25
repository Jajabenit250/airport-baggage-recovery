package rw.mku.baggage.domain.policy;

import rw.mku.baggage.domain.CaseStatus;

/**
 * Strategy for deciding whether a bag may be handed over.
 *
 * <p>Two interchangeable implementations ship with the system:
 * {@link StandardReleaseVerificationPolicy} for the ordinary desk workflow and
 * {@link ExceptionalReleaseVerificationPolicy} for the supervisor-signed path. Selecting one is
 * a configuration decision ({@code release.policy} in application.properties), so a station can
 * tighten its rules without a code change and tests can substitute a strict stub.</p>
 *
 * <p>Composition over inheritance is deliberate: the service <em>holds</em> a policy rather than
 * subclassing a "release service" per station. Behaviour can then vary at runtime and be
 * combined, which an inheritance hierarchy would fix at compile time.</p>
 */
@FunctionalInterface
public interface ReleaseVerificationPolicy {

    /** Evaluates the request and returns an approval, an escalation or a refusal. */
    ReleaseDecision verify(ReleaseRequest request);

    /** Name recorded in the audit trail so a past decision can be explained. */
    default String name() {
        return getClass().getSimpleName();
    }

    /**
     * Shared precondition every policy must respect: only a case that has reached
     * {@link CaseStatus#READY_FOR_RELEASE} can be released at all. Implementations call this
     * first, so no policy can accidentally permit a release from, say, SEARCHING.
     */
    static ReleaseDecision refuseIfNotReleasable(ReleaseRequest request) {
        CaseStatus status = request.baggageCase().status();
        if (status != CaseStatus.READY_FOR_RELEASE) {
            return ReleaseDecision.refused(
                    "case is %s, not %s".formatted(status, CaseStatus.READY_FOR_RELEASE));
        }
        return null;
    }
}
