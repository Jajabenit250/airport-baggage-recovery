package rw.mku.baggage.infrastructure.persistence;

import rw.mku.baggage.domain.DeliveryStatus;
import rw.mku.baggage.domain.model.CaseReference;
import rw.mku.baggage.domain.model.DeliveryTask;
import rw.mku.baggage.domain.repository.DeliveryTaskRepository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** JDBC implementation of {@link DeliveryTaskRepository}. */
public final class JdbcDeliveryTaskRepository extends JdbcSupport implements DeliveryTaskRepository {

    private static final String COLUMNS = """
            id, case_reference, courier_id, address, status, created_at,
            due_by, assigned_at, completed_at, failure_reason
            """;

    public JdbcDeliveryTaskRepository(Database database) {
        super(database);
    }

    @Override
    public Optional<DeliveryTask> findById(Long id) {
        if (id == null) {
            return Optional.empty();
        }
        return queryOne("SELECT " + COLUMNS + " FROM delivery_task WHERE id = ?",
                ps -> ps.setLong(1, id), JdbcDeliveryTaskRepository::mapTask);
    }

    @Override
    public Optional<DeliveryTask> findByCase(CaseReference reference) {
        if (reference == null) {
            return Optional.empty();
        }
        return queryOne("SELECT " + COLUMNS + " FROM delivery_task WHERE case_reference = ?",
                ps -> ps.setString(1, reference.value()), JdbcDeliveryTaskRepository::mapTask);
    }

    @Override
    public List<DeliveryTask> findByStatus(DeliveryStatus status) {
        return queryList("SELECT " + COLUMNS
                        + " FROM delivery_task WHERE status = ? ORDER BY due_by LIMIT 500",
                ps -> ps.setString(1, status.name()), JdbcDeliveryTaskRepository::mapTask);
    }

    @Override
    public List<DeliveryTask> findByCourier(long courierId) {
        return queryList("SELECT " + COLUMNS
                        + " FROM delivery_task WHERE courier_id = ? ORDER BY due_by LIMIT 500",
                ps -> ps.setLong(1, courierId), JdbcDeliveryTaskRepository::mapTask);
    }

    @Override
    public List<DeliveryTask> findOverdue(Instant now) {
        return queryList("SELECT " + COLUMNS + """
                 FROM delivery_task
                 WHERE status IN ('PENDING','ASSIGNED','IN_TRANSIT') AND due_by < ?
                 ORDER BY due_by
                 LIMIT 500
                """, ps -> setInstant(ps, 1, now), JdbcDeliveryTaskRepository::mapTask);
    }

    @Override
    public Map<Long, Integer> activeTaskCountByCourier() {
        Map<Long, Integer> counts = new HashMap<>();
        queryList("""
                SELECT courier_id, COUNT(*) AS active_count
                  FROM delivery_task
                 WHERE courier_id IS NOT NULL AND status IN ('ASSIGNED','IN_TRANSIT')
                 GROUP BY courier_id
                """, Binder.NONE, rs -> Map.entry(rs.getLong("courier_id"), rs.getInt("active_count")))
                .forEach(entry -> counts.put(entry.getKey(), entry.getValue()));
        return Map.copyOf(counts);
    }

    @Override
    public List<DeliveryTask> findAll() {
        return queryList("SELECT " + COLUMNS + " FROM delivery_task ORDER BY created_at DESC LIMIT 500",
                Binder.NONE, JdbcDeliveryTaskRepository::mapTask);
    }

    @Override
    public DeliveryTask save(DeliveryTask entity) {
        if (entity.id() == null) {
            long id = insertReturningKey("""
                    INSERT INTO delivery_task
                        (case_reference, courier_id, address, status, created_at,
                         due_by, assigned_at, completed_at, failure_reason)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, ps -> {
                ps.setString(1, entity.caseReference().value());
                setNullableLong(ps, 2, entity.courierId());
                ps.setString(3, entity.address());
                ps.setString(4, entity.status().name());
                setInstant(ps, 5, entity.createdAt());
                setInstant(ps, 6, entity.dueBy());
                setInstant(ps, 7, entity.assignedAt());
                setInstant(ps, 8, entity.completedAt());
                setNullableString(ps, 9, entity.failureReason());
            });
            return entity.withId(id);
        }

        int rows = update("""
                UPDATE delivery_task
                   SET courier_id = ?, status = ?, assigned_at = ?, completed_at = ?,
                       failure_reason = ?
                 WHERE id = ?
                """, ps -> {
            setNullableLong(ps, 1, entity.courierId());
            ps.setString(2, entity.status().name());
            setInstant(ps, 3, entity.assignedAt());
            setInstant(ps, 4, entity.completedAt());
            setNullableString(ps, 5, entity.failureReason());
            ps.setLong(6, entity.id());
        });
        if (rows == 0) {
            throw new DataAccessException("Delivery task " + entity.id() + " no longer exists");
        }
        return entity;
    }

    @Override
    public boolean deleteById(Long id) {
        return id != null && update("DELETE FROM delivery_task WHERE id = ? AND status = 'PENDING'",
                ps -> ps.setLong(1, id)) > 0;
    }

    @Override
    public boolean existsById(Long id) {
        return id != null && queryLong("SELECT COUNT(*) FROM delivery_task WHERE id = ?",
                ps -> ps.setLong(1, id), 0) > 0;
    }

    @Override
    public long count() {
        return queryLong("SELECT COUNT(*) FROM delivery_task", Binder.NONE, 0);
    }

    static DeliveryTask mapTask(ResultSet rs) throws SQLException {
        return new DeliveryTask(
                rs.getLong("id"),
                new CaseReference(rs.getString("case_reference")),
                getNullableLong(rs, "courier_id"),
                rs.getString("address"),
                DeliveryStatus.valueOf(rs.getString("status")),
                getInstant(rs, "created_at"),
                getInstant(rs, "due_by"),
                getInstant(rs, "assigned_at"),
                getInstant(rs, "completed_at"),
                rs.getString("failure_reason"));
    }
}
