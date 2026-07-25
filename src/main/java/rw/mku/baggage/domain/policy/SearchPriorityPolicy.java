package rw.mku.baggage.domain.policy;

import rw.mku.baggage.domain.Priority;
import rw.mku.baggage.domain.model.BaggageCase;

import java.time.Instant;
import java.util.Comparator;

/**
 * Strategy that decides how urgently a case should be searched.
 *
 * <p>Interchangeable at runtime through the {@code search.priority.policy} setting. The two
 * shipped implementations answer different operational questions — "how bad is the loss?"
 * versus "how soon does the passenger fly again?" — and a station can pick either without any
 * service code changing.</p>
 */
@FunctionalInterface
public interface SearchPriorityPolicy {

    /** Computes the priority a case should carry at the given moment. */
    Priority prioritise(BaggageCase baggageCase, Instant now);

    default String name() {
        return getClass().getSimpleName();
    }

    /**
     * Ordering for the search queue: highest priority first, then oldest first. Exposed here so
     * the Swing table, the dashboard and the reporting service cannot drift apart on what
     * "next to work" means.
     */
    static Comparator<BaggageCase> queueOrder() {
        return Comparator
                .comparingInt((BaggageCase c) -> c.priority().weight()).reversed()
                .thenComparing(BaggageCase::reportedAt)
                .thenComparing(c -> c.reference().value());
    }
}
