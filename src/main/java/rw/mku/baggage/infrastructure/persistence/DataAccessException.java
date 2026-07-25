package rw.mku.baggage.infrastructure.persistence;

import java.sql.SQLException;
import java.util.Optional;

/**
 * Infrastructure failure raised at the persistence boundary.
 *
 * <p>{@link SQLException} is translated here and never allowed to travel further. Two reasons:
 * services would otherwise have to import {@code java.sql} to catch it, which inverts the
 * dependency the layering is built on; and a raw SQL message can contain table names, column
 * names and fragments of the failing statement, which is information a UI or a protocol reply
 * should not hand back to a client.</p>
 *
 * <p>The original {@code SQLState} is preserved so callers can distinguish a constraint
 * violation from a lost connection without parsing English text.</p>
 */
public class DataAccessException extends RuntimeException {

    private final String sqlState;
    private final int vendorCode;

    public DataAccessException(String message, SQLException cause) {
        super(message, cause);
        this.sqlState = cause.getSQLState();
        this.vendorCode = cause.getErrorCode();
    }

    public DataAccessException(String message) {
        super(message);
        this.sqlState = null;
        this.vendorCode = 0;
    }

    public Optional<String> sqlState() {
        return Optional.ofNullable(sqlState);
    }

    public int vendorCode() {
        return vendorCode;
    }

    /** SQLState class 23 covers integrity-constraint violations across every JDBC driver. */
    public boolean isConstraintViolation() {
        return sqlState != null && sqlState.startsWith("23");
    }

    /** SQLState 40001 is a serialisation failure, 40P01/HYT00 are deadlock and lock timeout. */
    public boolean isConcurrencyFailure() {
        return sqlState != null
                && (sqlState.startsWith("40") || "HYT00".equals(sqlState));
    }
}
