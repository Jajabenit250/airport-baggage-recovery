package rw.mku.baggage.infrastructure.persistence;

import rw.mku.baggage.domain.model.AuditEvent;
import rw.mku.baggage.domain.repository.AuditEventRepository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * JDBC implementation of {@link AuditEventRepository}.
 *
 * <p>Insert-only. Because rows are written on the caller's connection, an audit entry is part of
 * the same transaction as the change it records: roll the transfer back and its audit row
 * disappears with it, so the trail never claims something happened that did not.</p>
 */
public final class JdbcAuditEventRepository extends JdbcSupport implements AuditEventRepository {

    private static final String COLUMNS = """
            id, occurred_at, actor_id, actor_name, action, entity_type,
            entity_id, outcome, detail, correlation_id
            """;

    public JdbcAuditEventRepository(Database database) {
        super(database);
    }

    @Override
    public Optional<AuditEvent> findById(Long id) {
        if (id == null) {
            return Optional.empty();
        }
        return queryOne("SELECT " + COLUMNS + " FROM audit_event WHERE id = ?",
                ps -> ps.setLong(1, id), JdbcAuditEventRepository::mapAudit);
    }

    @Override
    public List<AuditEvent> findRecent(int limit) {
        int capped = Math.clamp(limit, 1, 1000);
        return queryList("SELECT " + COLUMNS + " FROM audit_event ORDER BY occurred_at DESC, id DESC LIMIT ?",
                ps -> ps.setInt(1, capped), JdbcAuditEventRepository::mapAudit);
    }

    @Override
    public List<AuditEvent> findByEntity(String entityType, String entityId) {
        return queryList("SELECT " + COLUMNS + """
                 FROM audit_event
                 WHERE entity_type = ? AND entity_id = ?
                 ORDER BY occurred_at DESC, id DESC
                 LIMIT 500
                """, ps -> {
            ps.setString(1, entityType);
            ps.setString(2, entityId);
        }, JdbcAuditEventRepository::mapAudit);
    }

    @Override
    public List<AuditEvent> findByActor(long actorId, int limit) {
        int capped = Math.clamp(limit, 1, 1000);
        return queryList("SELECT " + COLUMNS + """
                 FROM audit_event WHERE actor_id = ?
                 ORDER BY occurred_at DESC, id DESC LIMIT ?
                """, ps -> {
            ps.setLong(1, actorId);
            ps.setInt(2, capped);
        }, JdbcAuditEventRepository::mapAudit);
    }

    @Override
    public List<AuditEvent> findByCorrelationId(String correlationId) {
        if (correlationId == null || correlationId.isBlank()) {
            return List.of();
        }
        return queryList("SELECT " + COLUMNS + """
                 FROM audit_event WHERE correlation_id = ? ORDER BY occurred_at, id
                """, ps -> ps.setString(1, correlationId), JdbcAuditEventRepository::mapAudit);
    }

    @Override
    public List<AuditEvent> findBetween(Instant fromInclusive, Instant toExclusive, int limit) {
        int capped = Math.clamp(limit, 1, 5000);
        return queryList("SELECT " + COLUMNS + """
                 FROM audit_event
                 WHERE occurred_at >= ? AND occurred_at < ?
                 ORDER BY occurred_at DESC, id DESC
                 LIMIT ?
                """, ps -> {
            setInstant(ps, 1, fromInclusive);
            setInstant(ps, 2, toExclusive);
            ps.setInt(3, capped);
        }, JdbcAuditEventRepository::mapAudit);
    }

    @Override
    public List<AuditEvent> findAll() {
        return findRecent(1000);
    }

    @Override
    public AuditEvent save(AuditEvent entity) {
        if (entity.id() != null) {
            throw new UnsupportedOperationException("Audit events cannot be modified");
        }
        long id = insertReturningKey("""
                INSERT INTO audit_event
                    (occurred_at, actor_id, actor_name, action, entity_type,
                     entity_id, outcome, detail, correlation_id)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, ps -> {
            setInstant(ps, 1, entity.occurredAt());
            setNullableLong(ps, 2, entity.actorId());
            ps.setString(3, entity.actorName());
            ps.setString(4, entity.action());
            ps.setString(5, entity.entityType());
            setNullableString(ps, 6, entity.entityId());
            ps.setString(7, entity.outcome().name());
            setNullableString(ps, 8, entity.detail());
            setNullableString(ps, 9, entity.correlationId());
        });
        return entity.withId(id);
    }

    @Override
    public boolean deleteById(Long id) {
        throw new UnsupportedOperationException("The audit trail cannot be deleted");
    }

    @Override
    public boolean existsById(Long id) {
        return id != null && queryLong("SELECT COUNT(*) FROM audit_event WHERE id = ?",
                ps -> ps.setLong(1, id), 0) > 0;
    }

    @Override
    public long count() {
        return queryLong("SELECT COUNT(*) FROM audit_event", Binder.NONE, 0);
    }

    static AuditEvent mapAudit(ResultSet rs) throws SQLException {
        return new AuditEvent(
                rs.getLong("id"),
                getInstant(rs, "occurred_at"),
                getNullableLong(rs, "actor_id"),
                rs.getString("actor_name"),
                rs.getString("action"),
                rs.getString("entity_type"),
                rs.getString("entity_id"),
                AuditEvent.Outcome.valueOf(rs.getString("outcome")),
                rs.getString("detail"),
                rs.getString("correlation_id"));
    }
}
