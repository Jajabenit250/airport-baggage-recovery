package rw.mku.baggage.infrastructure.persistence;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Shared JDBC plumbing for every repository.
 *
 * <p>Three properties are enforced here once instead of being re-implemented (and eventually
 * got wrong) in eight repositories:</p>
 * <ul>
 *   <li><b>Prepared statements only.</b> Every helper takes a static SQL string plus a binder;
 *       there is no method that accepts concatenated SQL, so an injection attempt arriving from a
 *       search box or a TCP frame becomes a bound parameter rather than syntax.</li>
 *   <li><b>Deterministic resource release.</b> Statements and result sets are opened in
 *       {@code try-with-resources}, so a failure mid-iteration cannot leak a cursor.</li>
 *   <li><b>One error boundary.</b> {@link SQLException} is translated to
 *       {@link DataAccessException} at this single point.</li>
 * </ul>
 *
 * <p>Timestamps cross the boundary as {@link OffsetDateTime} in UTC. Storing a wall-clock
 * {@code TIMESTAMP} would make custody ordering ambiguous for an hour every time the clocks
 * change — unacceptable for a chain of custody.</p>
 */
public abstract class JdbcSupport {

    protected final Database database;

    protected JdbcSupport(Database database) {
        this.database = database;
    }

    protected Connection connection() {
        return database.currentConnection();
    }

    /** Maps the current row of a result set. */
    @FunctionalInterface
    public interface RowMapper<T> {
        T map(ResultSet rs) throws SQLException;
    }

    /** Binds parameters to a prepared statement. */
    @FunctionalInterface
    public interface Binder {
        void bind(PreparedStatement statement) throws SQLException;

        Binder NONE = statement -> { };
    }

    // ------------------------------------------------------------------ queries

    protected <T> List<T> queryList(String sql, Binder binder, RowMapper<T> mapper) {
        try (PreparedStatement statement = connection().prepareStatement(sql)) {
            binder.bind(statement);
            try (ResultSet rs = statement.executeQuery()) {
                List<T> results = new ArrayList<>();
                while (rs.next()) {
                    results.add(mapper.map(rs));
                }
                return List.copyOf(results);
            }
        } catch (SQLException e) {
            throw fail("query failed", sql, e);
        }
    }

    protected <T> Optional<T> queryOne(String sql, Binder binder, RowMapper<T> mapper) {
        try (PreparedStatement statement = connection().prepareStatement(sql)) {
            binder.bind(statement);
            statement.setMaxRows(1);
            try (ResultSet rs = statement.executeQuery()) {
                return rs.next() ? Optional.ofNullable(mapper.map(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw fail("single-row query failed", sql, e);
        }
    }

    protected long queryLong(String sql, Binder binder, long fallback) {
        return queryOne(sql, binder, rs -> rs.getLong(1)).orElse(fallback);
    }

    // ------------------------------------------------------------------ updates

    protected int update(String sql, Binder binder) {
        try (PreparedStatement statement = connection().prepareStatement(sql)) {
            binder.bind(statement);
            return statement.executeUpdate();
        } catch (SQLException e) {
            throw fail("update failed", sql, e);
        }
    }

    protected long insertReturningKey(String sql, Binder binder) {
        try (PreparedStatement statement =
                     connection().prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            binder.bind(statement);
            statement.executeUpdate();
            try (ResultSet keys = statement.getGeneratedKeys()) {
                if (keys.next()) {
                    return keys.getLong(1);
                }
                throw new DataAccessException("Insert returned no generated key");
            }
        } catch (SQLException e) {
            throw fail("insert failed", sql, e);
        }
    }

    // ------------------------------------------------------------------ type helpers

    /**
     * Writes an instant as a UTC {@link LocalDateTime}.
     *
     * <p>Both schemas use a zone-free timestamp column and this layer is the only thing that ever
     * writes to them, so "the column holds UTC" is guaranteed at one point rather than assumed
     * everywhere. Passing an {@code OffsetDateTime} instead would let each driver apply its own
     * session time-zone conversion, and the same custody record would then read differently from
     * two clients in different zones.</p>
     */
    protected static void setInstant(PreparedStatement statement, int index, Instant value)
            throws SQLException {
        if (value == null) {
            statement.setNull(index, Types.TIMESTAMP);
        } else {
            statement.setObject(index, LocalDateTime.ofInstant(value, ZoneOffset.UTC));
        }
    }

    protected static Instant getInstant(ResultSet rs, String column) throws SQLException {
        LocalDateTime value = rs.getObject(column, LocalDateTime.class);
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }

    protected static void setNullableLong(PreparedStatement statement, int index, Long value)
            throws SQLException {
        if (value == null) {
            statement.setNull(index, Types.BIGINT);
        } else {
            statement.setLong(index, value);
        }
    }

    protected static Long getNullableLong(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }

    protected static void setNullableString(PreparedStatement statement, int index, String value)
            throws SQLException {
        if (value == null) {
            statement.setNull(index, Types.VARCHAR);
        } else {
            statement.setString(index, value);
        }
    }

    /**
     * Wraps a driver failure. The SQL text goes to the exception cause chain for the log, while
     * the message stays generic so it can be shown to a client without exposing the schema.
     */
    private DataAccessException fail(String what, String sql, SQLException e) {
        java.util.logging.Logger.getLogger(getClass().getName())
                .log(java.util.logging.Level.FINE, e, () -> what + ": " + sql);
        return new DataAccessException(
                "%s in %s [sqlstate=%s]".formatted(what, getClass().getSimpleName(), e.getSQLState()), e);
    }
}
