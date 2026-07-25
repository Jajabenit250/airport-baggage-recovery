package rw.mku.baggage.domain.model;

import rw.mku.baggage.domain.exception.ValidationException;

import java.time.Instant;
import java.util.Optional;

/**
 * The receipt produced when a bag leaves the system.
 *
 * <p>One per case, enforced by a unique constraint: a bag cannot be released twice, and the row
 * is the artefact a custody dispute is settled with months later. It records which policy made
 * the decision and, for an exceptional release, which supervisor signed and why.</p>
 *
 * @param id               surrogate key, null before persistence
 * @param caseReference    case that was released
 * @param releasedBy       user who performed the handover
 * @param decision         serialised {@code ReleaseDecision} summary
 * @param policyName       policy that produced the decision
 * @param supervisorId     approving supervisor for an exceptional release, else null
 * @param supervisorReason stated reason for the exception, else null
 * @param receiptCode      code printed on the passenger's receipt
 * @param releasedAt       when the handover happened
 */
public record ReleaseRecord(Long id,
                            CaseReference caseReference,
                            long releasedBy,
                            String decision,
                            String policyName,
                            Long supervisorId,
                            String supervisorReason,
                            String receiptCode,
                            Instant releasedAt) {

    public ReleaseRecord {
        var errors = new ValidationException.Collector();
        errors.check(caseReference != null, "caseReference", "is required");
        errors.check(releasedBy > 0, "releasedBy", "is required");
        errors.check(decision != null && !decision.isBlank() && decision.length() <= 200,
                "decision", "is required and must be at most 200 characters");
        errors.check(policyName != null && !policyName.isBlank(), "policyName", "is required");
        errors.check(receiptCode != null && receiptCode.matches("^[A-Z0-9-]{8,32}$"),
                "receiptCode", "must be 8-32 upper-case characters, digits or hyphens");
        errors.check(releasedAt != null, "releasedAt", "is required");
        // Either both exception fields are present or neither is; the database repeats this rule.
        errors.check((supervisorId == null) == (supervisorReason == null),
                "supervisorReason", "must accompany a supervisor id and vice versa");
        errors.throwIfInvalid("Release record");
    }

    /** Builds the receipt code shown to the passenger: {@code KGL-2026-000173-4F2A}. */
    public static String newReceiptCode(CaseReference reference, Instant at) {
        String suffix = Long.toHexString(at.toEpochMilli()).toUpperCase(java.util.Locale.ROOT);
        String tail = suffix.length() > 4 ? suffix.substring(suffix.length() - 4) : suffix;
        String base = reference.value().replace("-", "");
        return (base.length() > 20 ? base.substring(base.length() - 20) : base) + "-" + tail;
    }

    public boolean isExceptional() {
        return supervisorId != null;
    }

    public Optional<Long> supervisor() {
        return Optional.ofNullable(supervisorId);
    }

    public Optional<String> reason() {
        return Optional.ofNullable(supervisorReason);
    }

    public ReleaseRecord withId(long assignedId) {
        return new ReleaseRecord(assignedId, caseReference, releasedBy, decision, policyName,
                supervisorId, supervisorReason, receiptCode, releasedAt);
    }
}
