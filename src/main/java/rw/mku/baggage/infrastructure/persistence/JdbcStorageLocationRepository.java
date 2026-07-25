package rw.mku.baggage.infrastructure.persistence;

import rw.mku.baggage.domain.model.StorageLocation;
import rw.mku.baggage.domain.repository.StorageLocationRepository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/** JDBC implementation of {@link StorageLocationRepository}. */
public final class JdbcStorageLocationRepository extends JdbcSupport
        implements StorageLocationRepository {

    private static final String COLUMNS = "code, terminal, zone_code, label, is_secure";

    public JdbcStorageLocationRepository(Database database) {
        super(database);
    }

    @Override
    public Optional<StorageLocation> findById(String code) {
        return findByCode(code);
    }

    @Override
    public Optional<StorageLocation> findByCode(String code) {
        if (code == null || code.isBlank()) {
            return Optional.empty();
        }
        return queryOne("SELECT " + COLUMNS + " FROM storage_location WHERE code = ?",
                ps -> ps.setString(1, code.trim().toUpperCase(Locale.ROOT)),
                JdbcStorageLocationRepository::mapLocation);
    }

    @Override
    public List<StorageLocation> findAll() {
        return queryList("SELECT " + COLUMNS + " FROM storage_location ORDER BY terminal, code",
                Binder.NONE, JdbcStorageLocationRepository::mapLocation);
    }

    @Override
    public List<StorageLocation> findByTerminal(String terminal) {
        return queryList("SELECT " + COLUMNS + " FROM storage_location WHERE terminal = ? ORDER BY code",
                ps -> ps.setString(1, terminal), JdbcStorageLocationRepository::mapLocation);
    }

    @Override
    public List<StorageLocation> findSecure() {
        return queryList("SELECT " + COLUMNS
                        + " FROM storage_location WHERE is_secure = TRUE ORDER BY code",
                Binder.NONE, JdbcStorageLocationRepository::mapLocation);
    }

    @Override
    public StorageLocation save(StorageLocation entity) {
        // Insert-or-update keeps the reference table idempotent for the seed loader and admin
        // edits alike. The statement text is dialect-specific; the binding below is not.
        update(database.dialect().upsert("storage_location",
                new String[] { "code", "terminal", "zone_code", "label", "is_secure" },
                new String[] { "code" },
                new String[] { "terminal", "zone_code", "label", "is_secure" }), ps -> {
            ps.setString(1, entity.code());
            ps.setString(2, entity.terminal());
            ps.setString(3, entity.zone());
            ps.setString(4, entity.label());
            ps.setBoolean(5, entity.secure());
        });
        return entity;
    }

    @Override
    public boolean deleteById(String code) {
        return code != null && update("DELETE FROM storage_location WHERE code = ?",
                ps -> ps.setString(1, code.toUpperCase(Locale.ROOT))) > 0;
    }

    @Override
    public boolean existsById(String code) {
        return code != null && queryLong("SELECT COUNT(*) FROM storage_location WHERE code = ?",
                ps -> ps.setString(1, code.toUpperCase(Locale.ROOT)), 0) > 0;
    }

    @Override
    public long count() {
        return queryLong("SELECT COUNT(*) FROM storage_location", Binder.NONE, 0);
    }

    static StorageLocation mapLocation(ResultSet rs) throws SQLException {
        return new StorageLocation(
                rs.getString("code"),
                rs.getString("terminal"),
                rs.getString("zone_code"),
                rs.getString("label"),
                rs.getBoolean("is_secure"));
    }
}
