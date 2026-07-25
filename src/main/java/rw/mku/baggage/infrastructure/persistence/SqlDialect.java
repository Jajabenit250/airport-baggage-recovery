package rw.mku.baggage.infrastructure.persistence;

import java.util.Locale;

/**
 * The handful of places where MySQL and H2 genuinely differ.
 *
 * <p>MySQL is the deployment database; H2 in memory is what the automated test suite runs
 * against, so the build stays reproducible on a machine with no database server installed.
 * Supporting both is only worth doing because the difference is this small: two schema scripts
 * and the three fragments below. Everything else — every query in every repository — is plain
 * SQL that both engines accept unchanged.</p>
 *
 * <p>Confining the differences to one enum is the point. The alternative, scattering
 * {@code if (mysql)} through the repositories, is how a project ends up passing its tests on one
 * engine and failing in production on the other.</p>
 */
public enum SqlDialect {

    /** MySQL 8 or later. Requires generated-column and CHECK-constraint support. */
    MYSQL("db/schema-mysql.sql", "db/seed-mysql.sql"),

    /** H2 2.x, used in memory for tests and available as an offline fallback. */
    H2("db/schema-h2.sql", "db/seed-h2.sql");

    private final String schemaResource;
    private final String seedResource;

    SqlDialect(String schemaResource, String seedResource) {
        this.schemaResource = schemaResource;
        this.seedResource = seedResource;
    }

    /**
     * Identifies the dialect from a JDBC URL.
     *
     * @throws DataAccessException for an unrecognised URL — guessing would mean running MySQL DDL
     *                             against something else and failing halfway through
     */
    public static SqlDialect fromUrl(String jdbcUrl) {
        String url = jdbcUrl == null ? "" : jdbcUrl.toLowerCase(Locale.ROOT);
        if (url.startsWith("jdbc:mysql:") || url.startsWith("jdbc:mariadb:")) {
            return MYSQL;
        }
        if (url.startsWith("jdbc:h2:")) {
            return H2;
        }
        throw new DataAccessException(
                "Unsupported database URL '%s'. This system targets MySQL (jdbc:mysql:…) "
                        .formatted(jdbcUrl) + "and H2 (jdbc:h2:…).");
    }

    public String schemaResource() {
        return "/" + schemaResource;
    }

    public String seedResource() {
        return "/" + seedResource;
    }

    /**
     * Adds a whole number of hours to a timestamp column.
     *
     * <p>Used by the overdue predicate, which compares a case's age against the service target
     * for its priority.</p>
     */
    public String addHours(String hoursExpression, String timestampColumn) {
        return switch (this) {
            case MYSQL -> "DATE_ADD(%s, INTERVAL (%s) HOUR)".formatted(timestampColumn, hoursExpression);
            case H2 -> "DATEADD('HOUR', %s, %s)".formatted(hoursExpression, timestampColumn);
        };
    }

    /**
     * Insert-or-update for reference data.
     *
     * @param table          target table
     * @param columns        column list in insert order
     * @param keyColumns     columns forming the natural key
     * @param updateColumns  columns to overwrite when the key already exists
     */
    public String upsert(String table, String[] columns, String[] keyColumns, String[] updateColumns) {
        String columnList = String.join(", ", columns);
        String placeholders = String.join(", ", java.util.Collections.nCopies(columns.length, "?"));

        return switch (this) {
            case MYSQL -> {
                StringBuilder assignments = new StringBuilder();
                for (String column : updateColumns) {
                    if (!assignments.isEmpty()) {
                        assignments.append(", ");
                    }
                    // VALUES(col) is deprecated in MySQL 8; the aliased form is the current one.
                    assignments.append(column).append(" = new_row.").append(column);
                }
                yield "INSERT INTO %s (%s) VALUES (%s) AS new_row ON DUPLICATE KEY UPDATE %s"
                        .formatted(table, columnList, placeholders, assignments);
            }
            case H2 -> "MERGE INTO %s (%s) KEY (%s) VALUES (%s)"
                    .formatted(table, columnList, String.join(", ", keyColumns), placeholders);
        };
    }

    /** True when the engine enforces {@code SELECT … FOR UPDATE} row locks. */
    public boolean supportsSelectForUpdate() {
        return true;
    }

    public String displayName() {
        return switch (this) {
            case MYSQL -> "MySQL";
            case H2 -> "H2";
        };
    }
}
