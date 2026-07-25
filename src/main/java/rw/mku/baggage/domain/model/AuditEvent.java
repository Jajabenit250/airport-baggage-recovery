package rw.mku.baggage.domain.model;

import rw.mku.baggage.domain.exception.ValidationException;

import java.time.Instant;
import java.util.Optional;

/**
 * An append-only record of a security- or custody-relevant action.
 *
 * <p>Written inside the same transaction as the change it describes, so an audit row and the
 * state it refers to are committed or rolled back together — a rollback can never leave a
 * "released" audit entry behind for a release that did not happen.</p>
 *
 * <p>{@code correlationId} threads a single request through the TCP server, the service layer
 * and the log file, which is what makes a custody dispute traceable end to end.</p>
 *
 * @param id            surrogate key, null before persistence
 * @param occurredAt    server clock at the moment of the action
 * @param actorId       acting user, null for system-initiated actions
 * @param actorName     username or {@code system}, denormalised so history survives account deletion
 * @param action        verb such as {@code CASE_REGISTERED} or {@code RELEASE_APPROVED}
 * @param entityType    entity kind the action targeted
 * @param entityId      identifier of the target entity
 * @param outcome       SUCCESS or DENIED
 * @param detail        short, non-sensitive explanation
 * @param correlationId request id shared with the logs
 */
public record AuditEvent(Long id,
                         Instant occurredAt,
                         Long actorId,
                         String actorName,
                         String action,
                         String entityType,
                         String entityId,
                         Outcome outcome,
                         String detail,
                         String correlationId) {

    /** Result of the audited attempt. */
    public enum Outcome { SUCCESS, DENIED, FAILED }

    public AuditEvent {
        var errors = new ValidationException.Collector();
        errors.check(occurredAt != null, "occurredAt", "is required");
        errors.check(actorName != null && !actorName.isBlank(), "actorName", "is required");
        errors.check(action != null && action.matches("^[A-Z][A-Z0-9_]{2,47}$"),
                "action", "must be an upper-case verb such as CASE_REGISTERED");
        errors.check(entityType != null && !entityType.isBlank(), "entityType", "is required");
        errors.check(outcome != null, "outcome", "is required");
        errors.check(detail == null || detail.length() <= 1000, "detail",
                "must be at most 1000 characters");
        errors.throwIfInvalid("Audit event");
    }

    public static AuditEvent success(Long actorId, String actorName, String action,
                                     String entityType, String entityId,
                                     String detail, String correlationId) {
        return new AuditEvent(null, Instant.now(), actorId, actorName, action,
                entityType, entityId, Outcome.SUCCESS, detail, correlationId);
    }

    public static AuditEvent denied(Long actorId, String actorName, String action,
                                    String entityType, String entityId,
                                    String detail, String correlationId) {
        return new AuditEvent(null, Instant.now(), actorId, actorName, action,
                entityType, entityId, Outcome.DENIED, detail, correlationId);
    }

    public Optional<Long> actor() {
        return Optional.ofNullable(actorId);
    }

    public Optional<String> correlation() {
        return Optional.ofNullable(correlationId);
    }

    public AuditEvent withId(long assignedId) {
        return new AuditEvent(assignedId, occurredAt, actorId, actorName, action,
                entityType, entityId, outcome, detail, correlationId);
    }
}
