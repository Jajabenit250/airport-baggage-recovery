package rw.mku.baggage.domain;

import java.time.Duration;
import java.util.Locale;

/**
 * Search priority assigned to a baggage case.
 *
 * <p>Each constant carries the operational contract that goes with it, so the search-priority
 * policies, the ageing report and the dashboard's "overdue" calculation all read the same
 * numbers instead of hard-coding their own.</p>
 */
public enum Priority {

    LOW("Low", 1, Duration.ofHours(72)),
    STANDARD("Standard", 2, Duration.ofHours(48)),
    HIGH("High", 3, Duration.ofHours(12)),
    /** Medical shipments, unaccompanied minors' bags, security holds. */
    CRITICAL("Critical", 4, Duration.ofHours(4));

    private final String label;
    private final int weight;
    private final Duration searchTarget;

    Priority(String label, int weight, Duration searchTarget) {
        this.label = label;
        this.weight = weight;
        this.searchTarget = searchTarget;
    }

    public String label() {
        return label;
    }

    /** Higher weight sorts first in the search queue. */
    public int weight() {
        return weight;
    }

    /** Service-level target for moving a case out of {@link CaseStatus#SEARCHING}. */
    public Duration searchTarget() {
        return searchTarget;
    }

    public boolean isAtLeast(Priority other) {
        return this.weight >= other.weight;
    }

    public static Priority parse(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("Priority is required");
        }
        return valueOf(raw.trim().toUpperCase(Locale.ROOT));
    }
}
