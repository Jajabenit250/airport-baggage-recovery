package rw.mku.baggage.infrastructure.persistence;

import rw.mku.baggage.infrastructure.config.AppConfig;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Properties;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Owns JDBC connections and transaction boundaries.
 *
 * <p>Every unit of work runs inside {@link #inTransaction} or {@link #readOnly}. Those methods
 * open a connection, disable auto-commit, bind the connection to the calling thread, run the
 * work, and then commit or roll back — always closing the connection in a
 * {@code try-with-resources} block, so no path can leak one. Repositories never open or close a
 * connection themselves; they ask for {@link #currentConnection()}, which is what guarantees
 * that a case update and its audit row land in the <em>same</em> transaction.</p>
 *
 * <p>Nested calls join the outer transaction rather than starting a second one. Without that, a
 * service that calls another service would commit half of its work early, and the rollback
 * guarantee the brief demands would quietly stop holding.</p>
 *
 * <p>For an in-memory URL a single keep-alive connection is held open, because H2 discards a
 * {@code mem:} database the moment the last connection closes — without it the schema would
 * vanish between two transactions in a test.</p>
 */
public final class Database implements AutoCloseable {

    private static final Logger LOG = Logger.getLogger(Database.class.getName());

    private final String url;
    private final String username;
    private final String password;
    private final SqlDialect dialect;
    private final ThreadLocal<TransactionScope> active = new ThreadLocal<>();
    private final Connection keepAlive;
    private volatile boolean closed;

    public Database(String url, String username, String password) {
        this.url = url;
        this.username = username;
        this.password = password;
        this.dialect = SqlDialect.fromUrl(url);
        // H2 discards a mem: database when the last connection closes, so one is held open.
        // A server-backed database needs no such anchor.
        this.keepAlive = url.contains(":mem:") ? openRaw() : null;
    }

    public static Database from(AppConfig config) {
        String url = config.get("db.url", "jdbc:h2:./data/baggage;AUTO_SERVER=TRUE");
        // Both spellings are accepted: db.username is this project's name, db.user is what most
        // JDBC documentation and copied connection snippets use. Neither is given a value in the
        // packaged defaults, so whichever a deployment sets is the one that takes effect.
        String user = config.find("db.username")
                .or(() -> config.find("db.user"))
                .orElse("sa");
        // No default password in source: a deployment supplies BAGGAGE_DB_PASSWORD or the
        // untracked config/application.properties file.
        String password = config.get("db.password", "");
        LOG.info(() -> "Database configured at " + safeUrl(url)
                + " (" + SqlDialect.fromUrl(url).displayName() + ")");
        return new Database(url, user, password);
    }

    /** Which SQL engine this connection targets, for the few statements that differ. */
    public SqlDialect dialect() {
        return dialect;
    }

    // ------------------------------------------------------------------ transactions

    /** Work executed inside a transaction, with the connection supplied for convenience. */
    @FunctionalInterface
    public interface TransactionalWork<T> {
        T apply(Connection connection) throws SQLException;
    }

    /** Runs work in a read-write transaction, committing on success and rolling back on failure. */
    public <T> T inTransaction(TransactionalWork<T> work) {
        return execute(work, false);
    }

    /**
     * Void form of {@link #inTransaction(TransactionalWork)}. Named differently rather than
     * overloaded: a lambda body that happens to end in an expression would otherwise match both
     * signatures and the call would not compile.
     */
    public void runInTransaction(VoidWork work) {
        execute(connection -> {
            work.accept(connection);
            return null;
        }, false);
    }

    /** Runs work in a read-only transaction. The driver may optimise, and writes are refused. */
    public <T> T readOnly(TransactionalWork<T> work) {
        return execute(work, true);
    }

    /** Void work inside a transaction. */
    @FunctionalInterface
    public interface VoidWork {
        void accept(Connection connection) throws SQLException;
    }

    private <T> T execute(TransactionalWork<T> work, boolean readOnly) {
        if (closed) {
            throw new DataAccessException("Database has been closed");
        }
        TransactionScope existing = active.get();
        if (existing != null) {
            // Join the caller's transaction: one commit point per outermost call.
            try {
                return work.apply(existing.connection());
            } catch (SQLException e) {
                throw translate("nested unit of work failed", e);
            }
        }

        try (Connection connection = openRaw()) {
            connection.setAutoCommit(false);
            if (readOnly) {
                connection.setReadOnly(true);
            }
            active.set(new TransactionScope(connection));
            try {
                T result = work.apply(connection);
                connection.commit();
                return result;
            } catch (SQLException | RuntimeException e) {
                rollbackQuietly(connection);
                throw e instanceof SQLException sql
                        ? translate("transaction rolled back", sql)
                        : (RuntimeException) e;
            } finally {
                active.remove();
            }
        } catch (SQLException e) {
            throw translate("could not obtain a database connection", e);
        }
    }

    /**
     * The connection bound to this thread by the enclosing transaction.
     *
     * @throws DataAccessException when called outside {@link #inTransaction} or {@link #readOnly},
     *                             which is a programming error rather than a runtime condition
     */
    public Connection currentConnection() {
        TransactionScope scope = active.get();
        if (scope == null) {
            throw new DataAccessException(
                    "No active transaction. Repository calls must run inside "
                            + "Database.inTransaction(...) or Database.readOnly(...).");
        }
        return scope.connection();
    }

    public boolean hasActiveTransaction() {
        return active.get() != null;
    }

    private Connection openRaw() {
        try {
            Properties properties = new Properties();
            properties.setProperty("user", username);
            properties.setProperty("password", password);
            return DriverManager.getConnection(url, properties);
        } catch (SQLException e) {
            throw translate("could not connect to " + safeUrl(), e);
        }
    }

    private void rollbackQuietly(Connection connection) {
        try {
            connection.rollback();
            LOG.fine("Transaction rolled back");
        } catch (SQLException e) {
            LOG.log(Level.WARNING, "Rollback failed; the connection will be discarded", e);
        }
    }

    private DataAccessException translate(String what, SQLException e) {
        // Log the driver detail, expose only a summary: SQL text can reveal schema internals.
        LOG.log(Level.FINE, e, () -> "SQL failure (" + what + ")");
        return new DataAccessException(
                "%s [sqlstate=%s]".formatted(what, e.getSQLState()), e);
    }

    /** URL with any embedded credentials or parameters stripped, safe for logs and errors. */
    public String safeUrl() {
        return safeUrl(url);
    }

    /**
     * Strips everything after the first {@code ;} or {@code ?}.
     *
     * <p>A MySQL URL routinely carries {@code ?user=…&password=…}, and a connection URL is the
     * single most common way a database credential reaches a log file.</p>
     */
    static String safeUrl(String jdbcUrl) {
        int cut = jdbcUrl.length();
        for (char delimiter : new char[] { ';', '?' }) {
            int index = jdbcUrl.indexOf(delimiter);
            if (index >= 0) {
                cut = Math.min(cut, index);
            }
        }
        return jdbcUrl.substring(0, cut);
    }

    @Override
    public void close() {
        closed = true;
        if (keepAlive != null) {
            try {
                keepAlive.close();
            } catch (SQLException e) {
                LOG.log(Level.FINE, "Keep-alive connection close failed", e);
            }
        }
        LOG.fine("Database closed");
    }

    private record TransactionScope(Connection connection) {
    }
}
