package rw.mku.baggage.domain.model;

import rw.mku.baggage.domain.DeliveryStatus;
import rw.mku.baggage.domain.exception.ValidationException;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * Courier job that carries a recovered bag to the passenger.
 *
 * <p>Status changes go through {@link #assignTo}, {@link #startTransit}, {@link #complete} and
 * {@link #fail} rather than a public setter, so an illegal jump such as PENDING to DELIVERED is
 * impossible to express.</p>
 *
 * @param id            surrogate key, null before persistence
 * @param caseReference case being delivered
 * @param courierId     assigned courier, null while pending
 * @param address       delivery address captured at case registration
 * @param status        current delivery state
 * @param createdAt     when the task was raised
 * @param dueBy         service-level deadline
 * @param assignedAt    when a courier accepted it, null while pending
 * @param completedAt   when it was delivered or finally failed, null while active
 * @param failureReason why the attempt failed, null unless FAILED
 */
public record DeliveryTask(Long id,
                           CaseReference caseReference,
                           Long courierId,
                           String address,
                           DeliveryStatus status,
                           Instant createdAt,
                           Instant dueBy,
                           Instant assignedAt,
                           Instant completedAt,
                           String failureReason) {

    public DeliveryTask {
        var errors = new ValidationException.Collector();
        address = address == null ? null : address.trim();
        failureReason = failureReason == null ? null : failureReason.trim();

        errors.check(caseReference != null, "caseReference", "is required");
        errors.check(address != null && address.length() >= 5 && address.length() <= 400,
                "address", "must be 5-400 characters");
        errors.check(status != null, "status", "is required");
        errors.check(createdAt != null, "createdAt", "is required");
        errors.check(dueBy != null, "dueBy", "is required");
        errors.check(dueBy == null || createdAt == null || dueBy.isAfter(createdAt),
                "dueBy", "must be after the creation time");
        // Invariants that tie the state to the data it implies.
        if (status != null) {
            errors.check(status == DeliveryStatus.PENDING || courierId != null,
                    "courierId", "is required once the task leaves the pending state");
            errors.check(status != DeliveryStatus.FAILED || failureReason != null,
                    "failureReason", "is required for a failed delivery");
            errors.check(status != DeliveryStatus.DELIVERED || completedAt != null,
                    "completedAt", "is required for a delivered task");
        }
        errors.throwIfInvalid("Delivery task");
    }

    public static DeliveryTask raise(CaseReference reference, String address,
                                     Instant now, Duration serviceLevel) {
        return new DeliveryTask(null, reference, null, address, DeliveryStatus.PENDING,
                now, now.plus(serviceLevel), null, null, null);
    }

    public Optional<Long> courier() {
        return Optional.ofNullable(courierId);
    }

    public Optional<Instant> completion() {
        return Optional.ofNullable(completedAt);
    }

    public Optional<String> failure() {
        return Optional.ofNullable(failureReason);
    }

    public boolean isOverdue(Instant now) {
        return status.isActive() && now.isAfter(dueBy);
    }

    private DeliveryTask transitioned(DeliveryStatus target, Long courier, Instant assigned,
                                      Instant completed, String reason) {
        if (!status.canTransitionTo(target)) {
            throw new ValidationException(
                    "Cannot move delivery from %s to %s".formatted(status, target));
        }
        return new DeliveryTask(id, caseReference, courier, address, target,
                createdAt, dueBy, assigned, completed, reason);
    }

    public DeliveryTask assignTo(long courier, Instant when) {
        return transitioned(DeliveryStatus.ASSIGNED, courier, when, null, null);
    }

    public DeliveryTask startTransit() {
        return transitioned(DeliveryStatus.IN_TRANSIT, courierId, assignedAt, null, null);
    }

    public DeliveryTask complete(Instant when) {
        return transitioned(DeliveryStatus.DELIVERED, courierId, assignedAt, when, null);
    }

    public DeliveryTask fail(String reason, Instant when) {
        if (reason == null || reason.isBlank()) {
            throw ValidationException.of("failureReason", "is required when failing a delivery");
        }
        return transitioned(DeliveryStatus.FAILED, courierId, assignedAt, when, reason);
    }

    public DeliveryTask cancel() {
        return transitioned(DeliveryStatus.CANCELLED, courierId, assignedAt, completedAt, failureReason);
    }

    public DeliveryTask withId(long assignedId) {
        return new DeliveryTask(assignedId, caseReference, courierId, address, status,
                createdAt, dueBy, assignedAt, completedAt, failureReason);
    }
}
