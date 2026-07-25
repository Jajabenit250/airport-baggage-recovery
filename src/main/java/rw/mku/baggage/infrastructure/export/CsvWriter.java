package rw.mku.baggage.infrastructure.export;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * RFC 4180 CSV rendering and file export.
 *
 * <p>Two details that a naive {@code String.join(",", …)} gets wrong and that matter here:</p>
 * <ul>
 *   <li><b>Quoting.</b> A passenger name containing a comma, a quote or a newline would otherwise
 *       shift every following column, silently corrupting a compliance export.</li>
 *   <li><b>Formula injection.</b> A field starting with {@code =}, {@code +}, {@code -} or
 *       {@code @} is executed as a formula when the file is opened in a spreadsheet. Since fields
 *       here can contain text a passenger typed, such values are prefixed with an apostrophe.</li>
 * </ul>
 *
 * <p>Timestamps are written as ISO-8601 UTC so the file sorts lexicographically and does not
 * depend on the reader's locale.</p>
 */
public final class CsvWriter {

    private static final DateTimeFormatter ISO_UTC =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'").withZone(ZoneOffset.UTC);

    /** Excel and LibreOffice treat these leading characters as the start of a formula. */
    private static final String FORMULA_TRIGGERS = "=+-@\t\r";

    private final StringBuilder buffer = new StringBuilder(4096);
    private int columns = -1;

    /** Writes the header row and fixes the column count for every subsequent row. */
    public CsvWriter header(String... names) {
        if (columns >= 0) {
            throw new IllegalStateException("Header has already been written");
        }
        columns = names.length;
        return appendRow(List.of(names));
    }

    public CsvWriter row(Object... values) {
        if (columns >= 0 && values.length != columns) {
            // Caught here rather than producing a file that a reader will mis-parse later.
            throw new IllegalArgumentException(
                    "Row has %d values but the header declared %d columns"
                            .formatted(values.length, columns));
        }
        return appendRow(java.util.Arrays.stream(values).map(CsvWriter::render).toList());
    }

    private CsvWriter appendRow(List<String> cells) {
        for (int i = 0; i < cells.size(); i++) {
            if (i > 0) {
                buffer.append(',');
            }
            buffer.append(quote(cells.get(i)));
        }
        buffer.append("\r\n");
        return this;
    }

    private static String render(Object value) {
        return switch (value) {
            case null -> "";
            case Instant instant -> ISO_UTC.format(instant);
            case java.time.Duration duration -> String.valueOf(duration.toMinutes());
            case Double d -> String.format(java.util.Locale.ROOT, "%.2f", d);
            case java.util.Optional<?> optional -> optional.map(CsvWriter::render).orElse("");
            default -> String.valueOf(value);
        };
    }

    /** Quotes a field, neutralising both CSV structure and spreadsheet formulas. */
    static String quote(String raw) {
        String value = raw == null ? "" : raw;
        if (!value.isEmpty() && FORMULA_TRIGGERS.indexOf(value.charAt(0)) >= 0) {
            value = "'" + value;
        }
        boolean needsQuotes = value.indexOf(',') >= 0 || value.indexOf('"') >= 0
                || value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0
                || value.startsWith(" ") || value.endsWith(" ");
        if (!needsQuotes) {
            return value;
        }
        return '"' + value.replace("\"", "\"\"") + '"';
    }

    public String toCsv() {
        return buffer.toString();
    }

    public int rowCount() {
        return (int) buffer.chars().filter(c -> c == '\n').count();
    }

    /**
     * Writes the CSV to disk, creating parent directories as needed.
     *
     * @return the path actually written
     */
    public Path writeTo(Path directory, String fileName) {
        return writeContent(directory, fileName, buffer.toString());
    }

    /**
     * Writes already-rendered CSV content to disk.
     *
     * <p>Written with {@code CREATE_NEW} so an export never silently overwrites an earlier one —
     * a compliance export that quietly replaced yesterday's file would destroy evidence.</p>
     *
     * @return the path actually written
     */
    public static Path writeContent(Path directory, String fileName, String content) {
        Path target = directory.resolve(sanitiseFileName(fileName));
        try {
            Files.createDirectories(directory);
            Files.writeString(target, content, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            return target;
        } catch (java.nio.file.FileAlreadyExistsException e) {
            throw new IllegalStateException("Export " + target + " already exists", e);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not write export " + target, e);
        }
    }

    /**
     * Strips path separators and traversal segments.
     *
     * <p>Report names reach this method from a web request, so {@code ../../etc/passwd} must not
     * be able to steer the write outside the export directory.</p>
     */
    public static String sanitiseFileName(String fileName) {
        String cleaned = fileName.replaceAll("[^A-Za-z0-9._-]", "_");
        while (cleaned.startsWith(".")) {
            cleaned = cleaned.substring(1);
        }
        if (cleaned.isBlank()) {
            throw new IllegalArgumentException("Export file name is empty after sanitising");
        }
        return cleaned.length() > 120 ? cleaned.substring(0, 120) : cleaned;
    }

    /** Timestamped export name, e.g. {@code cases-20260725T091402Z.csv}. */
    public static String timestampedName(String prefix, Instant at) {
        return "%s-%s.csv".formatted(prefix,
                DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC).format(at));
    }
}
