package rw.mku.baggage.infrastructure.persistence;

import rw.mku.baggage.domain.model.CaseReference;
import rw.mku.baggage.domain.model.ReleaseRecord;
import rw.mku.baggage.domain.repository.ReleaseRecordRepository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * JDBC implementation of {@link ReleaseRecordRepository}.
 *
 * <p>The {@code uq_release_case} constraint is the last line of defence against a double
 * release: even if two callers somehow got past the row lock and the version check, the second
 * insert fails here and its whole transaction rolls back.</p>
 */
public final class JdbcReleaseRecordRepository extends JdbcSupport
        implements ReleaseRecordRepository {

    private static final String COLUMNS = """
            id, case_reference, released_by, decision, policy_name,
            supervisor_id, supervisor_reason, receipt_code, released_at
            """;

    public JdbcReleaseRecordRepository(Database database) {
        super(database);
    }

    @Override
    public Optional<ReleaseRecord> findById(Long id) {
        if (id == null) {
            return Optional.empty();
        }
        return queryOne("SELECT " + COLUMNS + " FROM release_record WHERE id = ?",
                ps -> ps.setLong(1, id), JdbcReleaseRecordRepository::mapRelease);
    }

    @Override
    public Optional<ReleaseRecord> findByCase(CaseReference reference) {
        if (reference == null) {
            return Optional.empty();
        }
        return queryOne("SELECT " + COLUMNS + " FROM release_record WHERE case_reference = ?",
                ps -> ps.setString(1, reference.value()), JdbcReleaseRecordRepository::mapRelease);
    }

    @Override
    public Optional<ReleaseRecord> findByReceiptCode(String receiptCode) {
        if (receiptCode == null || receiptCode.isBlank()) {
            return Optional.empty();
        }
        return queryOne("SELECT " + COLUMNS + " FROM release_record WHERE receipt_code = ?",
                ps -> ps.setString(1, receiptCode.trim().toUpperCase(java.util.Locale.ROOT)),
                JdbcReleaseRecordRepository::mapRelease);
    }

    @Override
    public List<ReleaseRecord> findExceptionalBetween(Instant fromInclusive, Instant toExclusive) {
        return queryList("SELECT " + COLUMNS + """
                 FROM release_record
                 WHERE supervisor_id IS NOT NULL AND released_at >= ? AND released_at < ?
                 ORDER BY released_at DESC
                 LIMIT 1000
                """, ps -> {
            setInstant(ps, 1, fromInclusive);
            setInstant(ps, 2, toExclusive);
        }, JdbcReleaseRecordRepository::mapRelease);
    }

    @Override
    public List<ReleaseRecord> findBetween(Instant fromInclusive, Instant toExclusive) {
        return queryList("SELECT " + COLUMNS + """
                 FROM release_record
                 WHERE released_at >= ? AND released_at < ?
                 ORDER BY released_at DESC
                 LIMIT 5000
                """, ps -> {
            setInstant(ps, 1, fromInclusive);
            setInstant(ps, 2, toExclusive);
        }, JdbcReleaseRecordRepository::mapRelease);
    }

    @Override
    public List<ReleaseRecord> findAll() {
        return queryList("SELECT " + COLUMNS
                        + " FROM release_record ORDER BY released_at DESC LIMIT 500",
                Binder.NONE, JdbcReleaseRecordRepository::mapRelease);
    }

    @Override
    public ReleaseRecord save(ReleaseRecord entity) {
        if (entity.id() != null) {
            throw new UnsupportedOperationException("Release receipts are immutable");
        }
        long id = insertReturningKey("""
                INSERT INTO release_record
                    (case_reference, released_by, decision, policy_name,
                     supervisor_id, supervisor_reason, receipt_code, released_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """, ps -> {
            ps.setString(1, entity.caseReference().value());
            ps.setLong(2, entity.releasedBy());
            ps.setString(3, entity.decision());
            ps.setString(4, entity.policyName());
            setNullableLong(ps, 5, entity.supervisorId());
            setNullableString(ps, 6, entity.supervisorReason());
            ps.setString(7, entity.receiptCode());
            setInstant(ps, 8, entity.releasedAt());
        });
        return entity.withId(id);
    }

    @Override
    public boolean deleteById(Long id) {
        throw new UnsupportedOperationException("Release receipts cannot be deleted");
    }

    @Override
    public boolean existsById(Long id) {
        return id != null && queryLong("SELECT COUNT(*) FROM release_record WHERE id = ?",
                ps -> ps.setLong(1, id), 0) > 0;
    }

    @Override
    public long count() {
        return queryLong("SELECT COUNT(*) FROM release_record", Binder.NONE, 0);
    }

    static ReleaseRecord mapRelease(ResultSet rs) throws SQLException {
        return new ReleaseRecord(
                rs.getLong("id"),
                new CaseReference(rs.getString("case_reference")),
                rs.getLong("released_by"),
                rs.getString("decision"),
                rs.getString("policy_name"),
                getNullableLong(rs, "supervisor_id"),
                rs.getString("supervisor_reason"),
                rs.getString("receipt_code"),
                getInstant(rs, "released_at"));
    }
}
