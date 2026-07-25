package rw.mku.baggage.domain.policy;

import rw.mku.baggage.domain.Priority;
import rw.mku.baggage.domain.model.BaggageCase;

import java.time.Duration;
import java.time.Instant;

/**
 * Hub rule: a bag whose owner is still flying beats a bag whose journey has ended.
 *
 * <p>Wraps the baseline policy and lifts the result when the passenger's onward departure is
 * close, so the two strategies compose instead of duplicating the ageing logic. A connection
 * that has already departed drops the case back to the baseline — chasing a bag onto a flight
 * that left is wasted effort, and the delivery workflow takes over.</p>
 */
public final class ConnectionRiskSearchPriorityPolicy implements SearchPriorityPolicy {

    private static final Duration CRITICAL_WINDOW = Duration.ofMinutes(90);
    private static final Duration HIGH_WINDOW = Duration.ofHours(4);

    private final SearchPriorityPolicy baseline;

    public ConnectionRiskSearchPriorityPolicy() {
        this(new StandardSearchPriorityPolicy());
    }

    public ConnectionRiskSearchPriorityPolicy(SearchPriorityPolicy baseline) {
        this.baseline = baseline;
    }

    @Override
    public Priority prioritise(BaggageCase baggageCase, Instant now) {
        Priority base = baseline.prioritise(baggageCase, now);
        if (!baggageCase.isOpen()) {
            return base;
        }

        return baggageCase.flight().timeToConnection(now)
                .filter(remaining -> !remaining.isNegative())
                .map(remaining -> {
                    if (remaining.compareTo(CRITICAL_WINDOW) <= 0) {
                        return Priority.CRITICAL;
                    }
                    if (remaining.compareTo(HIGH_WINDOW) <= 0) {
                        return base.isAtLeast(Priority.HIGH) ? base : Priority.HIGH;
                    }
                    return base;
                })
                .orElse(base);
    }

    @Override
    public String name() {
        return "connection-risk";
    }
}
