package rw.mku.baggage.domain.repository;

import rw.mku.baggage.domain.DeliveryStatus;
import rw.mku.baggage.domain.model.CaseReference;
import rw.mku.baggage.domain.model.DeliveryTask;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Persistence port for courier delivery tasks. */
public interface DeliveryTaskRepository extends Repository<DeliveryTask, Long> {

    Optional<DeliveryTask> findByCase(CaseReference reference);

    List<DeliveryTask> findByStatus(DeliveryStatus status);

    List<DeliveryTask> findByCourier(long courierId);

    List<DeliveryTask> findOverdue(Instant now);

    /** Active task counts per courier, used by the routing policies. */
    java.util.Map<Long, Integer> activeTaskCountByCourier();
}
