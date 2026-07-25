package rw.mku.baggage.domain;

import java.util.Locale;
import java.util.Set;

/** Lifecycle of a courier delivery task. */
public enum DeliveryStatus {

    PENDING("Pending"),
    ASSIGNED("Assigned"),
    IN_TRANSIT("In transit"),
    DELIVERED("Delivered"),
    FAILED("Failed"),
    CANCELLED("Cancelled");

    private final String label;

    DeliveryStatus(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public Set<DeliveryStatus> allowedTransitions() {
        return switch (this) {
            case PENDING -> Set.of(ASSIGNED, CANCELLED);
            case ASSIGNED -> Set.of(IN_TRANSIT, CANCELLED, FAILED);
            case IN_TRANSIT -> Set.of(DELIVERED, FAILED);
            // A failed attempt can be re-queued for another courier.
            case FAILED -> Set.of(ASSIGNED, CANCELLED);
            case DELIVERED, CANCELLED -> Set.of();
        };
    }

    public boolean canTransitionTo(DeliveryStatus target) {
        return target != null && allowedTransitions().contains(target);
    }

    public boolean isActive() {
        return this == PENDING || this == ASSIGNED || this == IN_TRANSIT;
    }

    public static DeliveryStatus parse(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("Delivery status is required");
        }
        return valueOf(raw.trim().toUpperCase(Locale.ROOT));
    }
}
