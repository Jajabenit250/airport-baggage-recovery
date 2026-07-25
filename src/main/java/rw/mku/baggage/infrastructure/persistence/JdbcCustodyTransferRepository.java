package rw.mku.baggage.infrastructure.persistence;

import rw.mku.baggage.domain.model.CaseReference;
import rw.mku.baggage.domain.model.CustodyTransfer;
import rw.mku.baggage.domain.repository.CustodyTransferRepository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * JDBC implementation of {@link CustodyTransferRepository}.
 *
 * <p>Strictly append-only: {@link #save} rejects an entity that already has an identifier and
 * {@link #deleteById} always throws. The chain of custody is evidence, and evidence that can be
 * edited after the fact is not evidence.</p>
 */
public final class JdbcCustodyTransferRepository extends JdbcSupport
        implements CustodyTransferRepository {

    private static final String COLUMNS = """
            id, case_reference, from_custodian_id, to_custodian_id, location_code,
            device_id, acknowledgement, note, occurred_at, recorded_at, request_id
            """;

    public JdbcCustodyTransferRepository(Database database) {
        super(database);
    }

    @Override
    public Optional<CustodyTransfer> findById(Long id) {
        if (id == null) {
            return Optional.empty();
        }
        return queryOne("SELECT " + COLUMNS + " FROM custody_transfer WHERE id = ?",
                ps -> ps.setLong(1, id), JdbcCustodyTransferRepository::mapTransfer);
    }

    @Override
    public Optional<CustodyTransfer> findByRequestId(String requestId) {
        if (requestId == null || requestId.isBlank()) {
            return Optional.empty();
        }
        return queryOne("SELECT " + COLUMNS + " FROM custody_transfer WHERE request_id = ?",
                ps -> ps.setString(1, requestId), JdbcCustodyTransferRepository::mapTransfer);
    }

    @Override
    public List<CustodyTransfer> findByCase(CaseReference reference) {
        if (reference == null) {
            return List.of();
        }
        return queryList("SELECT " + COLUMNS
                        + " FROM custody_transfer WHERE case_reference = ? ORDER BY occurred_at, id",
                ps -> ps.setString(1, reference.value()),
                JdbcCustodyTransferRepository::mapTransfer);
    }

    @Override
    public Optional<CustodyTransfer> findLatestForCase(CaseReference reference) {
        if (reference == null) {
            return Optional.empty();
        }
        return queryOne("SELECT " + COLUMNS + """
                 FROM custody_transfer
                 WHERE case_reference = ?
                 ORDER BY occurred_at DESC, id DESC
                """, ps -> ps.setString(1, reference.value()),
                JdbcCustodyTransferRepository::mapTransfer);
    }

    @Override
    public List<CustodyTransfer> findCurrentlyHeldBy(long custodianId) {
        // The latest link per case, restricted to those whose current holder is this user.
        return queryList("SELECT " + COLUMNS + """
                 FROM custody_transfer t
                 WHERE t.to_custodian_id = ?
                   AND t.id = (SELECT MAX(t2.id) FROM custody_transfer t2
                                WHERE t2.case_reference = t.case_reference)
                   AND EXISTS (SELECT 1 FROM baggage_case c
                                WHERE c.reference = t.case_reference
                                  AND c.status IN ('IN_CUSTODY','READY_FOR_RELEASE'))
                 ORDER BY t.occurred_at DESC
                """, ps -> ps.setLong(1, custodianId), JdbcCustodyTransferRepository::mapTransfer);
    }

    @Override
    public List<CustodyTransfer> findBetween(Instant fromInclusive, Instant toExclusive) {
        return queryList("SELECT " + COLUMNS + """
                 FROM custody_transfer
                 WHERE recorded_at >= ? AND recorded_at < ?
                 ORDER BY recorded_at
                 LIMIT 5000
                """, ps -> {
            setInstant(ps, 1, fromInclusive);
            setInstant(ps, 2, toExclusive);
        }, JdbcCustodyTransferRepository::mapTransfer);
    }

    @Override
    public List<CustodyTransfer> findAll() {
        return queryList("SELECT " + COLUMNS
                        + " FROM custody_transfer ORDER BY recorded_at DESC LIMIT 500",
                Binder.NONE, JdbcCustodyTransferRepository::mapTransfer);
    }

    @Override
    public CustodyTransfer save(CustodyTransfer entity) {
        if (entity.id() != null) {
            throw new UnsupportedOperationException(
                    "Custody transfers are immutable; record a new transfer instead");
        }
        long id = insertReturningKey("""
                INSERT INTO custody_transfer
                    (case_reference, from_custodian_id, to_custodian_id, location_code,
                     device_id, acknowledgement, note, occurred_at, recorded_at, request_id)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, ps -> {
            ps.setString(1, entity.caseReference().value());
            setNullableLong(ps, 2, entity.fromCustodian());
            ps.setLong(3, entity.toCustodian());
            ps.setString(4, entity.locationCode());
            ps.setString(5, entity.deviceId());
            ps.setString(6, entity.acknowledgement());
            setNullableString(ps, 7, entity.note());
            setInstant(ps, 8, entity.occurredAt());
            setInstant(ps, 9, entity.recordedAt());
            ps.setString(10, entity.requestId());
        });
        return entity.withId(id);
    }

    @Override
    public boolean deleteById(Long id) {
        throw new UnsupportedOperationException("The chain of custody cannot be edited");
    }

    @Override
    public boolean existsById(Long id) {
        return id != null && queryLong("SELECT COUNT(*) FROM custody_transfer WHERE id = ?",
                ps -> ps.setLong(1, id), 0) > 0;
    }

    @Override
    public long count() {
        return queryLong("SELECT COUNT(*) FROM custody_transfer", Binder.NONE, 0);
    }

    static CustodyTransfer mapTransfer(ResultSet rs) throws SQLException {
        return new CustodyTransfer(
                rs.getLong("id"),
                new CaseReference(rs.getString("case_reference")),
                getNullableLong(rs, "from_custodian_id"),
                rs.getLong("to_custodian_id"),
                rs.getString("location_code"),
                rs.getString("device_id"),
                rs.getString("acknowledgement"),
                rs.getString("note"),
                getInstant(rs, "occurred_at"),
                getInstant(rs, "recorded_at"),
                rs.getString("request_id"));
    }
}
