package rw.mku.baggage.domain.policy;

import rw.mku.baggage.domain.model.DeliveryTask;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Strategy for picking which courier gets a delivery task.
 *
 * <p>{@link NearestCourierRoutingPolicy} minimises driving time, {@link LeastLoadedRoutingPolicy}
 * keeps the fleet balanced. Both are pure functions of the candidate list, which makes them
 * trivial to unit test without a database or a courier.</p>
 */
public interface DeliveryRoutingPolicy {

    /**
     * A courier offered to the router.
     *
     * @param courierId   user id of the courier
     * @param name        display name
     * @param zone        zone the courier is currently working
     * @param distanceKm  road distance from the courier to the delivery address
     * @param activeTasks how many deliveries the courier already holds
     * @param available   false when off shift or at capacity
     */
    record CourierCandidate(long courierId, String name, String zone,
                            double distanceKm, int activeTasks, boolean available) {

        public CourierCandidate {
            if (distanceKm < 0) {
                throw new IllegalArgumentException("distanceKm cannot be negative");
            }
            if (activeTasks < 0) {
                throw new IllegalArgumentException("activeTasks cannot be negative");
            }
        }
    }

    /** Picks a courier, or empty when nobody can take the job right now. */
    Optional<CourierCandidate> choose(DeliveryTask task, List<CourierCandidate> candidates, Instant now);

    default String name() {
        return getClass().getSimpleName();
    }
}
