package rw.mku.baggage.domain.repository;

import rw.mku.baggage.domain.model.AuditEvent;

import java.time.Instant;
import java.util.List;

/**
 * Append-only audit trail port.
 *
 * <p>Rows are written inside the caller's transaction so the audit and the change it describes
 * commit together. The JDBC implementation rejects updates and deletes outright.</p>
 */
public interface AuditEventRepository extends Repository<AuditEvent, Long> {

    List<AuditEvent> findRecent(int limit);

    List<AuditEvent> findByEntity(String entityType, String entityId);

    List<AuditEvent> findByActor(long actorId, int limit);

    List<AuditEvent> findByCorrelationId(String correlationId);

    List<AuditEvent> findBetween(Instant fromInclusive, Instant toExclusive, int limit);
}
