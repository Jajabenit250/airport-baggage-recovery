package rw.mku.baggage.infrastructure.persistence;

import rw.mku.baggage.domain.ScanType;
import rw.mku.baggage.domain.model.BagTag;
import rw.mku.baggage.domain.model.CaseReference;
import rw.mku.baggage.domain.model.ScanEvent;
import rw.mku.baggage.domain.repository.ScanEventRepository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * JDBC implementation of {@link ScanEventRepository}.
 *
 * <p>Reads are ordered by {@code occurred_at}, the device clock, not by insertion order. A
 * handheld that buffered reads while offline replays them out of order, and ordering by arrival
 * would produce a scan trail that contradicts what actually happened on the ramp.</p>
 */
public final class JdbcScanEventRepository extends JdbcSupport implements ScanEventRepository {

    private static final String COLUMNS = """
            id, bag_tag, scan_type, location_code, device_id, operator_id,
            case_reference, occurred_at, recorded_at, request_id
            """;

    public JdbcScanEventRepository(Database database) {
        super(database);
    }

    @Override
    public Optional<ScanEvent> findById(Long id) {
        if (id == null) {
            return Optional.empty();
        }
        return queryOne("SELECT " + COLUMNS + " FROM scan_event WHERE id = ?",
                ps -> ps.setLong(1, id), JdbcScanEventRepository::mapScan);
    }

    @Override
    public Optional<ScanEvent> findByRequestId(String requestId) {
        if (requestId == null || requestId.isBlank()) {
            return Optional.empty();
        }
        return queryOne("SELECT " + COLUMNS + " FROM scan_event WHERE request_id = ?",
                ps -> ps.setString(1, requestId), JdbcScanEventRepository::mapScan);
    }

    @Override
    public List<ScanEvent> findByCase(CaseReference reference) {
        if (reference == null) {
            return List.of();
        }
        return queryList("SELECT " + COLUMNS
                        + " FROM scan_event WHERE case_reference = ? ORDER BY occurred_at, id",
                ps -> ps.setString(1, reference.value()), JdbcScanEventRepository::mapScan);
    }

    @Override
    public List<ScanEvent> findByBagTag(BagTag tag, int limit) {
        if (tag == null) {
            return List.of();
        }
        int capped = Math.clamp(limit, 1, 500);
        return queryList("SELECT " + COLUMNS
                        + " FROM scan_event WHERE bag_tag = ? ORDER BY occurred_at DESC LIMIT ?",
                ps -> {
                    ps.setString(1, tag.value());
                    ps.setInt(2, capped);
                }, JdbcScanEventRepository::mapScan);
    }

    @Override
    public List<ScanEvent> findRecent(int limit) {
        int capped = Math.clamp(limit, 1, 500);
        return queryList("SELECT " + COLUMNS + " FROM scan_event ORDER BY recorded_at DESC LIMIT ?",
                ps -> ps.setInt(1, capped), JdbcScanEventRepository::mapScan);
    }

    @Override
    public List<ScanEvent> findBetween(Instant fromInclusive, Instant toExclusive) {
        return queryList("SELECT " + COLUMNS + """
                 FROM scan_event
                 WHERE recorded_at >= ? AND recorded_at < ?
                 ORDER BY recorded_at
                 LIMIT 5000
                """, ps -> {
            setInstant(ps, 1, fromInclusive);
            setInstant(ps, 2, toExclusive);
        }, JdbcScanEventRepository::mapScan);
    }

    @Override
    public int attachUnmatchedToCase(BagTag tag, CaseReference reference) {
        return update("""
                UPDATE scan_event SET case_reference = ?
                 WHERE bag_tag = ? AND case_reference IS NULL
                """, ps -> {
            ps.setString(1, reference.value());
            ps.setString(2, tag.value());
        });
    }

    @Override
    public List<ScanEvent> findAll() {
        return findRecent(500);
    }

    @Override
    public ScanEvent save(ScanEvent entity) {
        if (entity.id() != null) {
            // The scan trail is append-only; correcting a read means recording a new one.
            throw new UnsupportedOperationException("Scan events are immutable once recorded");
        }
        long id = insertReturningKey("""
                INSERT INTO scan_event
                    (bag_tag, scan_type, location_code, device_id, operator_id,
                     case_reference, occurred_at, recorded_at, request_id)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, ps -> {
            ps.setString(1, entity.bagTag().value());
            ps.setString(2, entity.scanType().name());
            ps.setString(3, entity.locationCode());
            ps.setString(4, entity.deviceId());
            setNullableLong(ps, 5, entity.operatorId());
            setNullableString(ps, 6,
                    entity.caseReference() == null ? null : entity.caseReference().value());
            setInstant(ps, 7, entity.occurredAt());
            setInstant(ps, 8, entity.recordedAt());
            ps.setString(9, entity.requestId());
        });
        return entity.withId(id);
    }

    @Override
    public boolean deleteById(Long id) {
        throw new UnsupportedOperationException("Scan events are never deleted");
    }

    @Override
    public boolean existsById(Long id) {
        return id != null && queryLong("SELECT COUNT(*) FROM scan_event WHERE id = ?",
                ps -> ps.setLong(1, id), 0) > 0;
    }

    @Override
    public long count() {
        return queryLong("SELECT COUNT(*) FROM scan_event", Binder.NONE, 0);
    }

    static ScanEvent mapScan(ResultSet rs) throws SQLException {
        String reference = rs.getString("case_reference");
        return new ScanEvent(
                rs.getLong("id"),
                new BagTag(rs.getString("bag_tag")),
                ScanType.valueOf(rs.getString("scan_type")),
                rs.getString("location_code"),
                rs.getString("device_id"),
                getNullableLong(rs, "operator_id"),
                reference == null ? null : new CaseReference(reference),
                getInstant(rs, "occurred_at"),
                getInstant(rs, "recorded_at"),
                rs.getString("request_id"));
    }
}
