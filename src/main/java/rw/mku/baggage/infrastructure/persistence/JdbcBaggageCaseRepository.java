package rw.mku.baggage.infrastructure.persistence;

import rw.mku.baggage.domain.CaseStatus;
import rw.mku.baggage.domain.MishandlingType;
import rw.mku.baggage.domain.Priority;
import rw.mku.baggage.domain.model.BagTag;
import rw.mku.baggage.domain.model.BaggageCase;
import rw.mku.baggage.domain.model.CaseReference;
import rw.mku.baggage.domain.model.DamageReport;
import rw.mku.baggage.domain.model.FlightSegment;
import rw.mku.baggage.domain.repository.BaggageCaseRepository;
import rw.mku.baggage.domain.repository.CaseQuery;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * JDBC implementation of {@link BaggageCaseRepository}.
 *
 * <p>Two parts carry most of the engineering weight:</p>
 *
 * <p><b>Concurrency.</b> {@link #findByReferenceForUpdate} takes a row lock, and
 * {@link #updateIfVersionMatches} writes only when the version is unchanged, returning empty
 * otherwise. Together they make "two concurrent transfers, exactly one winner" a property of the
 * database rather than of application-level synchronisation — which matters because the
 * competing actors are in different processes and, in a real deployment, on different hosts.</p>
 *
 * <p><b>Dynamic search without string-built SQL.</b> {@link #search} assembles predicates, but
 * every user-supplied value becomes a {@code ?} placeholder bound afterwards. The only text ever
 * concatenated into a statement is a generated run of {@code ?} separators for {@code IN}
 * clauses, whose length comes from an enum set the client cannot extend.</p>
 */
public final class JdbcBaggageCaseRepository extends JdbcSupport implements BaggageCaseRepository {

    private static final String SELECT_JOINED = """
            SELECT c.id, c.reference, c.bag_tag, c.carrier_code, c.flight_number,
                   c.origin_airport, c.destination_airport, c.scheduled_arrival,
                   c.connection_departure, c.mishandling_type, c.status, c.priority,
                   c.description, c.damage_notes, c.damage_photos, c.damage_recorded_at,
                   c.current_custodian_id, c.current_location, c.reported_at, c.located_at,
                   c.released_at, c.closed_at, c.opened_by, c.version,
                   p.id AS p_id, p.full_name AS p_full_name, p.record_locator AS p_record_locator,
                   p.email AS p_email, p.phone AS p_phone,
                   p.delivery_address AS p_delivery_address, p.document_suffix AS p_document_suffix
              FROM baggage_case c
              JOIN passenger p ON p.id = c.passenger_id
            """;

    /** Hours a case of each priority may stay open before it counts as overdue. */
    private static final String OVERDUE_HOURS_EXPRESSION = """
            CASE c.priority WHEN 'CRITICAL' THEN 4 WHEN 'HIGH' THEN 12
                            WHEN 'STANDARD' THEN 48 ELSE 72 END
            """;

    public JdbcBaggageCaseRepository(Database database) {
        super(database);
    }

    // ------------------------------------------------------------------ reads

    @Override
    public Optional<BaggageCase> findById(Long id) {
        if (id == null) {
            return Optional.empty();
        }
        return queryOne(SELECT_JOINED + " WHERE c.id = ?", ps -> ps.setLong(1, id),
                JdbcBaggageCaseRepository::mapCase);
    }

    @Override
    public Optional<BaggageCase> findByReference(CaseReference reference) {
        if (reference == null) {
            return Optional.empty();
        }
        return queryOne(SELECT_JOINED + " WHERE c.reference = ?",
                ps -> ps.setString(1, reference.value()), JdbcBaggageCaseRepository::mapCase);
    }

    @Override
    public Optional<BaggageCase> findByReferenceForUpdate(CaseReference reference) {
        if (reference == null) {
            return Optional.empty();
        }
        // FOR UPDATE blocks a second transaction here until this one commits or rolls back.
        return queryOne(SELECT_JOINED + " WHERE c.reference = ? FOR UPDATE",
                ps -> ps.setString(1, reference.value()), JdbcBaggageCaseRepository::mapCase);
    }

    @Override
    public List<BaggageCase> findByBagTag(BagTag tag) {
        if (tag == null) {
            return List.of();
        }
        return queryList(SELECT_JOINED + " WHERE c.bag_tag = ? ORDER BY c.reported_at DESC",
                ps -> ps.setString(1, tag.value()), JdbcBaggageCaseRepository::mapCase);
    }

    @Override
    public Optional<BaggageCase> findOpenByBagTag(BagTag tag) {
        if (tag == null) {
            return Optional.empty();
        }
        return queryOne(SELECT_JOINED
                        + " WHERE c.bag_tag = ? AND c.status NOT IN ('RELEASED','CLOSED')",
                ps -> ps.setString(1, tag.value()), JdbcBaggageCaseRepository::mapCase);
    }

    @Override
    public List<BaggageCase> findAll() {
        return queryList(SELECT_JOINED + " ORDER BY c.reported_at DESC LIMIT 500",
                Binder.NONE, JdbcBaggageCaseRepository::mapCase);
    }

    @Override
    public List<BaggageCase> search(CaseQuery query) {
        Predicates predicates = buildPredicates(query, database.dialect());
        String sql = SELECT_JOINED + predicates.whereClause()
                + " ORDER BY CASE c.priority WHEN 'CRITICAL' THEN 4 WHEN 'HIGH' THEN 3"
                + " WHEN 'STANDARD' THEN 2 ELSE 1 END DESC, c.reported_at DESC"
                + " LIMIT ? OFFSET ?";

        List<Object> parameters = new ArrayList<>(predicates.parameters());
        parameters.add(query.limit());
        parameters.add(query.offset());

        return queryList(sql, ps -> bindAll(ps, parameters), JdbcBaggageCaseRepository::mapCase);
    }

    @Override
    public long countMatching(CaseQuery query) {
        Predicates predicates = buildPredicates(query, database.dialect());
        String sql = "SELECT COUNT(*) FROM baggage_case c JOIN passenger p ON p.id = c.passenger_id"
                + predicates.whereClause();
        return queryLong(sql, ps -> bindAll(ps, predicates.parameters()), 0);
    }

    // ------------------------------------------------------------------ writes

    @Override
    public BaggageCase save(BaggageCase entity) {
        if (entity.id() == null) {
            long id = insertReturningKey("""
                    INSERT INTO baggage_case
                        (reference, bag_tag, passenger_id, carrier_code, flight_number,
                         origin_airport, destination_airport, scheduled_arrival, connection_departure,
                         mishandling_type, status, priority, description, damage_notes, damage_photos,
                         damage_recorded_at, current_custodian_id, current_location, reported_at,
                         located_at, released_at, closed_at, opened_by, version)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, ps -> bindCase(ps, entity, 1));
            return entity.withId(id);
        }

        int rows = update("""
                UPDATE baggage_case
                   SET status = ?, priority = ?, description = ?, damage_notes = ?,
                       damage_photos = ?, damage_recorded_at = ?, current_custodian_id = ?,
                       current_location = ?, located_at = ?, released_at = ?, closed_at = ?,
                       version = version + 1
                 WHERE id = ?
                """, ps -> {
            ps.setString(1, entity.status().name());
            ps.setString(2, entity.priority().name());
            ps.setString(3, entity.description());
            bindDamage(ps, 4, entity.damageReport());
            setNullableLong(ps, 7, entity.currentCustodianId());
            setNullableString(ps, 8, entity.currentLocation());
            setInstant(ps, 9, entity.locatedAt());
            setInstant(ps, 10, entity.releasedAt());
            setInstant(ps, 11, entity.closedAt());
            ps.setLong(12, entity.id());
        });
        if (rows == 0) {
            throw new DataAccessException("Case " + entity.reference() + " no longer exists");
        }
        return entity.withVersion(entity.version() + 1);
    }

    @Override
    public Optional<BaggageCase> updateIfVersionMatches(BaggageCase modified, long expectedVersion) {
        int rows = update("""
                UPDATE baggage_case
                   SET status = ?, priority = ?, description = ?, damage_notes = ?,
                       damage_photos = ?, damage_recorded_at = ?, current_custodian_id = ?,
                       current_location = ?, located_at = ?, released_at = ?, closed_at = ?,
                       version = version + 1
                 WHERE reference = ? AND version = ?
                """, ps -> {
            ps.setString(1, modified.status().name());
            ps.setString(2, modified.priority().name());
            ps.setString(3, modified.description());
            bindDamage(ps, 4, modified.damageReport());
            setNullableLong(ps, 7, modified.currentCustodianId());
            setNullableString(ps, 8, modified.currentLocation());
            setInstant(ps, 9, modified.locatedAt());
            setInstant(ps, 10, modified.releasedAt());
            setInstant(ps, 11, modified.closedAt());
            ps.setString(12, modified.reference().value());
            ps.setLong(13, expectedVersion);
        });
        // Zero rows means another transaction committed a change first: this caller lost.
        return rows == 0 ? Optional.empty() : Optional.of(modified.withVersion(expectedVersion + 1));
    }

    /**
     * Takes the next case number for a station and year under a row lock.
     *
     * <p>The lock is what stops two agents registering simultaneously and being handed the same
     * reference. The only moment not covered by it is the very first case of a year, when there
     * is no row to lock yet: two transactions can both find nothing and both insert, and one
     * loses on the primary key. That is caught and retried rather than prevented, because it can
     * happen at most once per station per year and the retry immediately finds the row the
     * winner committed.</p>
     */
    @Override
    public long nextCaseSequence(String stationCode, LocalDate date) {
        String station = stationCode.toUpperCase(Locale.ROOT);
        int year = date.getYear();

        Optional<Long> existing = readSequenceForUpdate(station, year);
        if (existing.isPresent()) {
            update("""
                    UPDATE case_sequence SET next_value = next_value + 1
                     WHERE station_code = ? AND seq_year = ?
                    """, ps -> {
                ps.setString(1, station);
                ps.setInt(2, year);
            });
            return existing.get();
        }

        try {
            update("INSERT INTO case_sequence (station_code, seq_year, next_value) VALUES (?, ?, 2)",
                    ps -> {
                        ps.setString(1, station);
                        ps.setInt(2, year);
                    });
            return 1;
        } catch (DataAccessException e) {
            if (!e.isConstraintViolation()) {
                throw e;
            }
            // Another transaction created the counter first; take a number from it instead.
            long current = readSequenceForUpdate(station, year).orElseThrow(() ->
                    new DataAccessException("Case sequence for " + station + " " + year
                            + " vanished after a duplicate-key conflict"));
            update("""
                    UPDATE case_sequence SET next_value = next_value + 1
                     WHERE station_code = ? AND seq_year = ?
                    """, ps -> {
                ps.setString(1, station);
                ps.setInt(2, year);
            });
            return current;
        }
    }

    private Optional<Long> readSequenceForUpdate(String station, int year) {
        return queryOne("""
                SELECT next_value FROM case_sequence
                 WHERE station_code = ? AND seq_year = ? FOR UPDATE
                """, ps -> {
            ps.setString(1, station);
            ps.setInt(2, year);
        }, rs -> rs.getLong("next_value"));
    }

    @Override
    public boolean deleteById(Long id) {
        // Cases are closed, never deleted: the chain of custody must remain reconstructable.
        throw new UnsupportedOperationException(
                "Baggage cases are closed, not deleted; use CaseService.close(...)");
    }

    @Override
    public boolean existsById(Long id) {
        return id != null && queryLong("SELECT COUNT(*) FROM baggage_case WHERE id = ?",
                ps -> ps.setLong(1, id), 0) > 0;
    }

    @Override
    public long count() {
        return queryLong("SELECT COUNT(*) FROM baggage_case", Binder.NONE, 0);
    }

    // ------------------------------------------------------------------ query building

    private record Predicates(String whereClause, List<Object> parameters) {
    }

    private static Predicates buildPredicates(CaseQuery query, SqlDialect dialect) {
        List<String> clauses = new ArrayList<>();
        List<Object> parameters = new ArrayList<>();

        query.searchText().ifPresent(text -> {
            String pattern = "%" + JdbcPassengerRepository.escapeLike(text).toUpperCase(Locale.ROOT) + "%";
            clauses.add("""
                    (UPPER(c.reference) LIKE ? ESCAPE '\\' OR c.bag_tag LIKE ? ESCAPE '\\'
                     OR UPPER(p.full_name) LIKE ? ESCAPE '\\' OR UPPER(p.record_locator) LIKE ? ESCAPE '\\')
                    """);
            parameters.add(pattern);
            parameters.add(pattern);
            parameters.add(pattern);
            parameters.add(pattern);
        });

        if (!query.statuses().isEmpty()) {
            clauses.add("c.status IN (" + placeholders(query.statuses().size()) + ")");
            query.statuses().stream().map(Enum::name).forEach(parameters::add);
        }
        if (!query.priorities().isEmpty()) {
            clauses.add("c.priority IN (" + placeholders(query.priorities().size()) + ")");
            query.priorities().stream().map(Enum::name).forEach(parameters::add);
        }
        if (!query.types().isEmpty()) {
            clauses.add("c.mishandling_type IN (" + placeholders(query.types().size()) + ")");
            query.types().stream().map(Enum::name).forEach(parameters::add);
        }
        query.from().ifPresent(from -> {
            clauses.add("c.reported_at >= ?");
            parameters.add(from);
        });
        query.to().ifPresent(to -> {
            clauses.add("c.reported_at < ?");
            parameters.add(to);
        });
        query.custodian().ifPresent(custodianId -> {
            clauses.add("c.current_custodian_id = ?");
            parameters.add(custodianId);
        });
        if (query.overdueOnly()) {
            // The only engine-specific fragment in any query: date arithmetic.
            clauses.add("c.status NOT IN ('RELEASED','CLOSED') AND "
                    + dialect.addHours(OVERDUE_HOURS_EXPRESSION, "c.reported_at") + " < ?");
            parameters.add(Instant.now());
        }

        String where = clauses.isEmpty() ? "" : " WHERE " + String.join(" AND ", clauses);
        return new Predicates(where, List.copyOf(parameters));
    }

    /** Generates {@code ?, ?, ?} — length only, never any caller-supplied text. */
    private static String placeholders(int count) {
        String[] marks = new String[count];
        Arrays.fill(marks, "?");
        return String.join(", ", marks);
    }

    private static void bindAll(PreparedStatement statement, List<Object> parameters)
            throws SQLException {
        for (int i = 0; i < parameters.size(); i++) {
            Object value = parameters.get(i);
            int index = i + 1;
            switch (value) {
                case String s -> statement.setString(index, s);
                case Long l -> statement.setLong(index, l);
                case Integer n -> statement.setInt(index, n);
                case Boolean b -> statement.setBoolean(index, b);
                case Instant instant ->
                        statement.setObject(index, LocalDateTime.ofInstant(instant, ZoneOffset.UTC));
                case null -> statement.setNull(index, java.sql.Types.NULL);
                default -> throw new DataAccessException(
                        "Unsupported query parameter type " + value.getClass().getName());
            }
        }
    }

    // ------------------------------------------------------------------ mapping

    private static void bindCase(PreparedStatement ps, BaggageCase entity, int offset)
            throws SQLException {
        int i = offset;
        ps.setString(i++, entity.reference().value());
        ps.setString(i++, entity.bagTag().value());
        ps.setLong(i++, entity.passenger().id());
        FlightSegment flight = entity.flight();
        ps.setString(i++, flight.carrierCode());
        ps.setString(i++, flight.flightNumber());
        ps.setString(i++, flight.originAirport());
        ps.setString(i++, flight.destinationAirport());
        setInstant(ps, i++, flight.scheduledArrival());
        setInstant(ps, i++, flight.connectionDeparture());
        ps.setString(i++, entity.mishandlingType().name());
        ps.setString(i++, entity.status().name());
        ps.setString(i++, entity.priority().name());
        ps.setString(i++, entity.description());
        bindDamage(ps, i, entity.damageReport());
        i += 3;
        setNullableLong(ps, i++, entity.currentCustodianId());
        setNullableString(ps, i++, entity.currentLocation());
        setInstant(ps, i++, entity.reportedAt());
        setInstant(ps, i++, entity.locatedAt());
        setInstant(ps, i++, entity.releasedAt());
        setInstant(ps, i++, entity.closedAt());
        ps.setString(i++, entity.openedBy());
        ps.setLong(i, entity.version());
    }

    /** Writes the three damage columns starting at {@code index}: notes, photo hashes, timestamp. */
    private static void bindDamage(PreparedStatement ps, int index, DamageReport report)
            throws SQLException {
        if (report == null) {
            setNullableString(ps, index, null);
            setNullableString(ps, index + 1, null);
            setInstant(ps, index + 2, null);
        } else {
            ps.setString(index, report.notes());
            setNullableString(ps, index + 1,
                    report.photoHashes().isEmpty() ? null : String.join(",", report.photoHashes()));
            setInstant(ps, index + 2, report.recordedAt());
        }
    }

    static BaggageCase mapCase(ResultSet rs) throws SQLException {
        String photos = rs.getString("damage_photos");
        String notes = rs.getString("damage_notes");
        Instant damageAt = getInstant(rs, "damage_recorded_at");
        DamageReport damage = notes == null ? null : new DamageReport(
                notes,
                photos == null || photos.isBlank() ? List.of() : List.of(photos.split(",")),
                damageAt == null ? getInstant(rs, "reported_at") : damageAt);

        return new BaggageCase(
                rs.getLong("id"),
                new CaseReference(rs.getString("reference")),
                new BagTag(rs.getString("bag_tag")),
                JdbcPassengerRepository.mapJoinedPassenger(rs),
                new FlightSegment(
                        rs.getString("carrier_code"),
                        rs.getString("flight_number"),
                        rs.getString("origin_airport"),
                        rs.getString("destination_airport"),
                        getInstant(rs, "scheduled_arrival"),
                        getInstant(rs, "connection_departure")),
                MishandlingType.valueOf(rs.getString("mishandling_type")),
                CaseStatus.valueOf(rs.getString("status")),
                Priority.valueOf(rs.getString("priority")),
                rs.getString("description"),
                damage,
                getNullableLong(rs, "current_custodian_id"),
                rs.getString("current_location"),
                getInstant(rs, "reported_at"),
                getInstant(rs, "located_at"),
                getInstant(rs, "released_at"),
                getInstant(rs, "closed_at"),
                rs.getString("opened_by"),
                rs.getLong("version"));
    }
}
