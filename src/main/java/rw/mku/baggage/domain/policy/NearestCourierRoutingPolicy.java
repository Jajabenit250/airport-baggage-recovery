package rw.mku.baggage.domain.policy;

import rw.mku.baggage.domain.model.DeliveryTask;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Chooses the closest available courier, breaking ties on the lighter workload.
 *
 * <p>A hard cap on concurrent tasks stops the nearest courier from being handed every job in the
 * zone, which is the failure mode a pure distance rule always produces.</p>
 */
public final class NearestCourierRoutingPolicy implements DeliveryRoutingPolicy {

    private static final int MAX_CONCURRENT_TASKS = 6;

    @Override
    public Optional<CourierCandidate> choose(DeliveryTask task,
                                             List<CourierCandidate> candidates,
                                             Instant now) {
        return candidates.stream()
                .filter(CourierCandidate::available)
                .filter(c -> c.activeTasks() < MAX_CONCURRENT_TASKS)
                .min(Comparator.comparingDouble(CourierCandidate::distanceKm)
                        .thenComparingInt(CourierCandidate::activeTasks)
                        .thenComparingLong(CourierCandidate::courierId));
    }

    @Override
    public String name() {
        return "nearest-first";
    }
}
