package rw.mku.baggage.domain.policy;

import java.util.List;

/**
 * Outcome of running a {@link ReleaseVerificationPolicy}.
 *
 * <p>Sealed, so the compiler can prove that every {@code switch} over a decision handles all
 * three outcomes. That matters here: silently falling through an unhandled case in release
 * handling is exactly the bug that hands someone else's bag over. Adding a fourth outcome later
 * turns every incomplete switch in the codebase into a compile error rather than a runtime
 * surprise.</p>
 */
public sealed interface ReleaseDecision
        permits ReleaseDecision.Approved,
                ReleaseDecision.RequiresSupervisorApproval,
                ReleaseDecision.Refused {

    /** Short machine-readable summary used in audit rows and protocol replies. */
    String summary();

    /**
     * Verification passed cleanly.
     *
     * @param checksPassed names of the checks that matched, for the audit trail
     */
    record Approved(List<String> checksPassed) implements ReleaseDecision {
        public Approved {
            checksPassed = List.copyOf(checksPassed);
        }

        @Override
        public String summary() {
            return "APPROVED(" + String.join(",", checksPassed) + ")";
        }
    }

    /**
     * Verification is incomplete but the release may still proceed if a supervisor signs for it
     * with a reason.
     *
     * @param missingChecks checks that could not be satisfied
     */
    record RequiresSupervisorApproval(List<String> missingChecks) implements ReleaseDecision {
        public RequiresSupervisorApproval {
            missingChecks = List.copyOf(missingChecks);
        }

        @Override
        public String summary() {
            return "NEEDS_SUPERVISOR(" + String.join(",", missingChecks) + ")";
        }
    }

    /**
     * Release must not happen, whatever anyone signs.
     *
     * @param reason why the release is impossible, e.g. the case is not ready for release
     */
    record Refused(String reason) implements ReleaseDecision {
        @Override
        public String summary() {
            return "REFUSED(" + reason + ")";
        }
    }

    static ReleaseDecision approved(String... checks) {
        return new Approved(List.of(checks));
    }

    static ReleaseDecision needsSupervisor(String... missing) {
        return new RequiresSupervisorApproval(List.of(missing));
    }

    static ReleaseDecision refused(String reason) {
        return new Refused(reason);
    }
}
