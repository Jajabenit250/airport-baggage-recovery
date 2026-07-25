package rw.mku.baggage.infrastructure.persistence;

import rw.mku.baggage.domain.model.ContactInfo;
import rw.mku.baggage.domain.model.Passenger;
import rw.mku.baggage.domain.repository.PassengerRepository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/** JDBC implementation of {@link PassengerRepository}. */
public final class JdbcPassengerRepository extends JdbcSupport implements PassengerRepository {

    private static final String COLUMNS =
            "id, full_name, record_locator, email, phone, delivery_address, document_suffix";

    public JdbcPassengerRepository(Database database) {
        super(database);
    }

    @Override
    public Optional<Passenger> findById(Long id) {
        if (id == null) {
            return Optional.empty();
        }
        return queryOne("SELECT " + COLUMNS + " FROM passenger WHERE id = ?",
                ps -> ps.setLong(1, id), JdbcPassengerRepository::mapPassenger);
    }

    @Override
    public Optional<Passenger> findByRecordLocator(String recordLocator) {
        if (recordLocator == null || recordLocator.isBlank()) {
            return Optional.empty();
        }
        return queryOne("SELECT " + COLUMNS + " FROM passenger WHERE record_locator = ?",
                ps -> ps.setString(1, recordLocator.trim().toUpperCase(Locale.ROOT)),
                JdbcPassengerRepository::mapPassenger);
    }

    @Override
    public List<Passenger> searchByName(String fragment, int limit) {
        if (fragment == null || fragment.isBlank()) {
            return List.of();
        }
        // The wildcards are added to the *bound value*, never to the SQL text, and LIKE
        // metacharacters in the input are escaped so a search for "%" is a literal search.
        String pattern = "%" + escapeLike(fragment.trim()) + "%";
        int capped = Math.clamp(limit, 1, 200);
        return queryList("""
                SELECT %s FROM passenger
                 WHERE UPPER(full_name) LIKE UPPER(?) ESCAPE '\\'
                 ORDER BY full_name
                 LIMIT ?
                """.formatted(COLUMNS), ps -> {
            ps.setString(1, pattern);
            ps.setInt(2, capped);
        }, JdbcPassengerRepository::mapPassenger);
    }

    @Override
    public List<Passenger> findAll() {
        return queryList("SELECT " + COLUMNS + " FROM passenger ORDER BY full_name LIMIT 500",
                Binder.NONE, JdbcPassengerRepository::mapPassenger);
    }

    @Override
    public Passenger save(Passenger entity) {
        ContactInfo contact = entity.contact();
        if (entity.id() == null) {
            long id = insertReturningKey("""
                    INSERT INTO passenger
                        (full_name, record_locator, email, phone, delivery_address, document_suffix)
                    VALUES (?, ?, ?, ?, ?, ?)
                    """, ps -> {
                ps.setString(1, entity.fullName());
                ps.setString(2, entity.recordLocator());
                setNullableString(ps, 3, contact.email());
                setNullableString(ps, 4, contact.phone());
                setNullableString(ps, 5, contact.deliveryAddress());
                setNullableString(ps, 6, entity.documentSuffix());
            });
            return entity.withId(id);
        }

        int rows = update("""
                UPDATE passenger
                   SET full_name = ?, record_locator = ?, email = ?, phone = ?,
                       delivery_address = ?, document_suffix = ?
                 WHERE id = ?
                """, ps -> {
            ps.setString(1, entity.fullName());
            ps.setString(2, entity.recordLocator());
            setNullableString(ps, 3, contact.email());
            setNullableString(ps, 4, contact.phone());
            setNullableString(ps, 5, contact.deliveryAddress());
            setNullableString(ps, 6, entity.documentSuffix());
            ps.setLong(7, entity.id());
        });
        if (rows == 0) {
            throw new DataAccessException("Passenger " + entity.id() + " no longer exists");
        }
        return entity;
    }

    @Override
    public boolean deleteById(Long id) {
        return id != null && update("DELETE FROM passenger WHERE id = ?",
                ps -> ps.setLong(1, id)) > 0;
    }

    @Override
    public boolean existsById(Long id) {
        return id != null && queryLong("SELECT COUNT(*) FROM passenger WHERE id = ?",
                ps -> ps.setLong(1, id), 0) > 0;
    }

    @Override
    public long count() {
        return queryLong("SELECT COUNT(*) FROM passenger", Binder.NONE, 0);
    }

    /** Escapes {@code %}, {@code _} and the escape character itself for a LIKE pattern. */
    static String escapeLike(String raw) {
        return raw.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    static Passenger mapPassenger(ResultSet rs) throws SQLException {
        return new Passenger(
                rs.getLong("id"),
                rs.getString("full_name"),
                rs.getString("record_locator"),
                new ContactInfo(rs.getString("email"), rs.getString("phone"),
                        rs.getString("delivery_address")),
                rs.getString("document_suffix"));
    }

    /** Maps a passenger from a joined query where columns carry a {@code p_} prefix. */
    static Passenger mapJoinedPassenger(ResultSet rs) throws SQLException {
        return new Passenger(
                rs.getLong("p_id"),
                rs.getString("p_full_name"),
                rs.getString("p_record_locator"),
                new ContactInfo(rs.getString("p_email"), rs.getString("p_phone"),
                        rs.getString("p_delivery_address")),
                rs.getString("p_document_suffix"));
    }
}
