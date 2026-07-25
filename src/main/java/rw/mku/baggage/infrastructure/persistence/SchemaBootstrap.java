package rw.mku.baggage.infrastructure.persistence;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;

/**
 * Creates the schema and loads reference data at start-up.
 *
 * <p>Runs the packaged {@code db/schema.sql} and {@code db/seed.sql}, both written to be
 * idempotent ({@code CREATE ... IF NOT EXISTS}, {@code MERGE ... KEY}). Start-up therefore works
 * the same on an empty directory and on an existing database, which is what makes "clone the
 * project and run it" true rather than aspirational.</p>
 *
 * <p>The whole bootstrap runs in one transaction: a half-created schema is worse than none, and
 * a failure part-way leaves the database exactly as it was.</p>
 */
public final class SchemaBootstrap {

    private static final Logger LOG = Logger.getLogger(SchemaBootstrap.class.getName());

    private final Database database;

    public SchemaBootstrap(Database database) {
        this.database = database;
    }

    /**
     * Creates missing tables and merges reference rows. Safe to call on every launch.
     *
     * <p>The scripts are chosen by dialect. They are kept as two separate files rather than one
     * file with conditionals because DDL is exactly where the engines differ most — identity
     * columns, generated columns, index syntax — and a script that tries to serve both ends up
     * serving neither well.</p>
     */
    public void run() {
        String schemaResource = database.dialect().schemaResource();
        String seedResource = database.dialect().seedResource();

        database.inTransaction(connection -> {
            int schemaStatements = executeScript(connection, readResource(schemaResource), schemaResource);
            int seedStatements = executeScript(connection, readResource(seedResource), seedResource);
            LOG.info(() -> "Schema bootstrap complete on %s: %d DDL and %d reference statements"
                    .formatted(database.dialect().displayName(), schemaStatements, seedStatements));
            return null;
        });
    }

    /** Runs an additional script from disk, e.g. a station-specific reference data file. */
    public void runFile(Path file) {
        if (!Files.isRegularFile(file)) {
            LOG.warning(() -> "SQL script not found, skipping: " + file);
            return;
        }
        String sql;
        try {
            sql = Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read " + file, e);
        }
        database.inTransaction(connection -> executeScript(connection, sql, file.toString()));
    }

    private static int executeScript(Connection connection, String script, String name) {
        List<String> statements = splitStatements(script);
        try (Statement statement = connection.createStatement()) {
            for (String sql : statements) {
                statement.execute(sql);
            }
        } catch (SQLException e) {
            throw new DataAccessException("Failed executing " + name, e);
        }
        return statements.size();
    }

    /**
     * Splits a script on semicolons, ignoring {@code --} comments and semicolons inside string
     * literals. Deliberately small: the scripts are ours, and a full SQL parser here would be
     * more code than the schema it loads.
     */
    static List<String> splitStatements(String script) {
        List<String> statements = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inLineComment = false;
        boolean inString = false;

        for (int i = 0; i < script.length(); i++) {
            char c = script.charAt(i);
            char next = i + 1 < script.length() ? script.charAt(i + 1) : '\0';

            if (inLineComment) {
                if (c == '\n') {
                    inLineComment = false;
                    current.append(c);
                }
                continue;
            }
            if (!inString && c == '-' && next == '-') {
                inLineComment = true;
                i++;
                continue;
            }
            if (c == '\'') {
                inString = !inString;
            }
            if (c == ';' && !inString) {
                addIfMeaningful(statements, current);
                current.setLength(0);
                continue;
            }
            current.append(c);
        }
        addIfMeaningful(statements, current);
        return statements;
    }

    private static void addIfMeaningful(List<String> statements, StringBuilder buffer) {
        String sql = buffer.toString().trim();
        if (!sql.isEmpty()) {
            statements.add(sql);
        }
    }

    private static String readResource(String resource) {
        try (InputStream in = SchemaBootstrap.class.getResourceAsStream(resource)) {
            if (in == null) {
                throw new DataAccessException("Packaged SQL script " + resource + " is missing");
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read " + resource, e);
        }
    }
}
