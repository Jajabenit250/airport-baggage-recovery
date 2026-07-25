package rw.mku.baggage.domain.policy;

import rw.mku.baggage.domain.exception.ValidationException;

import java.time.Duration;
import java.time.Instant;

/**
 * A supervisor's signature on an exceptional release.
 *
 * <p>The reason is mandatory and length-checked because "supervisor said yes" with no stated
 * ground is unauditable. Approvals also expire: an approval granted hours earlier must not be
 * reused for a different passenger at the same desk later in the shift.</p>
 *
 * @param supervisorId   approving supervisor
 * @param supervisorName denormalised name for the audit row
 * @param reason         why the standard verification was waived
 * @param approvedAt     when the approval was given
 */
public record SupervisorApproval(long supervisorId, String supervisorName,
                                 String reason, Instant approvedAt) {

    /** Approvals are only good for this long; after that a fresh signature is required. */
    public static final Duration VALIDITY = Duration.ofMinutes(30);

    public SupervisorApproval {
        var errors = new ValidationException.Collector();
        supervisorName = supervisorName == null ? null : supervisorName.trim();
        reason = reason == null ? null : reason.trim();

        errors.check(supervisorId > 0, "supervisorId", "is required");
        errors.check(supervisorName != null && !supervisorName.isBlank(),
                "supervisorName", "is required");
        errors.check(reason != null && reason.length() >= 10 && reason.length() <= 500,
                "reason", "must be 10-500 characters explaining the exception");
        errors.check(approvedAt != null, "approvedAt", "is required");
        errors.throwIfInvalid("Supervisor approval");
    }

    public boolean isValidAt(Instant now) {
        return !now.isAfter(approvedAt.plus(VALIDITY)) && !now.isBefore(approvedAt);
    }
}
