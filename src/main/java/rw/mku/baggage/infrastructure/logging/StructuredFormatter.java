package rw.mku.baggage.infrastructure.logging;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.logging.Formatter;
import java.util.logging.LogRecord;

/**
 * One line per event, machine-parsable and human-readable:
 *
 * <pre>2026-07-25T09:14:02.881Z INFO  [scanner-7] cid=k3f9a1b2c7de baggage.tcp.server - accepted SCAN req=…</pre>
 *
 * <p>Fixed field order matters more than prettiness: log lines from three processes (TCP server,
 * desktop, dashboard) end up in the same place, and {@code cid=} is what lets an investigator
 * pull one custody dispute out of thousands of lines with a single grep.</p>
 *
 * <p>Message text is sanitised before it is written. A scanner is free to send a payload
 * containing newlines, and an attacker who can inject a newline into a log file can forge log
 * entries; replacing control characters removes that entirely.</p>
 */
public final class StructuredFormatter extends Formatter {

    private static final DateTimeFormatter TIMESTAMP =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneId.of("UTC"));

    @Override
    public String format(LogRecord record) {
        StringBuilder sb = new StringBuilder(160);
        sb.append(TIMESTAMP.format(Instant.ofEpochMilli(record.getMillis())))
                .append(' ')
                .append(pad(record.getLevel().getName(), 7))
                .append('[').append(sanitise(threadName(record))).append("] ")
                .append("cid=").append(CorrelationId.currentOrDash()).append(' ')
                .append(shortLogger(record.getLoggerName())).append(" - ")
                .append(sanitise(formatMessage(record)));

        if (record.getThrown() != null) {
            StringWriter trace = new StringWriter();
            try (PrintWriter writer = new PrintWriter(trace)) {
                record.getThrown().printStackTrace(writer);
            }
            sb.append(System.lineSeparator()).append(trace);
        }
        return sb.append(System.lineSeparator()).toString();
    }

    private static String threadName(LogRecord record) {
        String name = Thread.currentThread().getName();
        return name.isEmpty() ? "thread-" + record.getLongThreadID() : name;
    }

    private static String shortLogger(String loggerName) {
        if (loggerName == null) {
            return "root";
        }
        return loggerName.startsWith("rw.mku.baggage.")
                ? loggerName.substring("rw.mku.baggage.".length())
                : loggerName;
    }

    private static String pad(String value, int width) {
        return value.length() >= width ? value.substring(0, width) : value + " ".repeat(width - value.length());
    }

    /** Strips CR, LF and other control characters so no caller can forge extra log lines. */
    static String sanitise(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            sb.append(Character.isISOControl(c) ? '·' : c);
        }
        return sb.toString();
    }
}
