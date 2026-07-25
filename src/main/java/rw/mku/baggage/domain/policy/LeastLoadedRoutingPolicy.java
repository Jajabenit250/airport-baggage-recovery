package rw.mku.baggage.domain.policy;

import rw.mku.baggage.domain.model.DeliveryTask;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Chooses the least loaded available courier, breaking ties on distance.
 *
 * <p>Used at peak, when spreading the queue matters more than saving kilometres: an overdue task
 * additionally ignores the distance preference entirely, because a late bag should go to whoever
 * can start now.</p>
 */
public final class LeastLoadedRoutingPolicy implements DeliveryRoutingPolicy {

    private static final double MAX_REASONABLE_DISTANCE_KM = 60.0;

    @Override
    public Optional<CourierCandidate> choose(DeliveryTask task,
                                             List<CourierCandidate> candidates,
                                             Instant now) {
        boolean overdue = task.isOverdue(now);

        Comparator<CourierCandidate> order = Comparator
                .comparingInt(CourierCandidate::activeTasks)
                .thenComparingDouble(CourierCandidate::distanceKm)
                .thenComparingLong(CourierCandidate::courierId);

        return candidates.stream()
                .filter(CourierCandidate::available)
                .filter(c -> overdue || c.distanceKm() <= MAX_REASONABLE_DISTANCE_KM)
                .min(order);
    }

    @Override
    public String name() {
        return "least-loaded";
    }
}
