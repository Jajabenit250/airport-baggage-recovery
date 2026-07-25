package rw.mku.baggage.net.protocol;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Text encoding of a {@link Message}.
 *
 * <pre>
 * BRP/1.0 SCAN scan-7f2a91c4
 * tag: 0731402118
 * scan-type: MATCH
 * location: T1-BELT-03
 * occurred-at: 2026-07-25T09:14:02Z
 * </pre>
 *
 * <p>A line-oriented text format rather than binary or JSON: it can be read straight off a
 * {@code tcpdump}, typed by hand into {@code nc} when diagnosing a scanner on the ramp, and
 * needs no third-party parser. The framing layer supplies the length, so this format never has
 * to be self-delimiting.</p>
 *
 * <p>Header values are escaped, so a value containing a newline cannot forge extra headers — the
 * text-protocol equivalent of SQL injection, and the reason the escaping is not optional.</p>
 */
public final class ProtocolCodec {

    private static final Pattern HEADER_NAME = Pattern.compile("^[a-z][a-z0-9-]{0,31}$");
    private static final int MAX_HEADER_VALUE = 1024;
    private static final int MAX_LINES = 64;

    private ProtocolCodec() {
    }

    // ------------------------------------------------------------------ encode

    public static String encode(Message message) {
        StringBuilder sb = new StringBuilder(128);
        sb.append(Message.VERSION).append(' ')
                .append(message.type().name()).append(' ')
                .append(message.requestId() == null ? Message.NO_REQUEST_ID : message.requestId())
                .append('\n');
        message.headers().forEach((name, value) ->
                sb.append(name).append(": ").append(escape(value)).append('\n'));
        return sb.toString();
    }

    // ------------------------------------------------------------------ decode

    /**
     * Parses a payload into a message.
     *
     * @throws ProtocolException for a malformed request line, unknown version, unknown type,
     *                           malformed header name, or a payload with too many lines
     */
    public static Message decode(String payload) {
        if (payload == null || payload.isBlank()) {
            throw new ProtocolException(ErrorCode.BAD_FRAME, "Empty frame payload");
        }
        String[] lines = payload.split("\n", -1);
        if (lines.length > MAX_LINES) {
            throw new ProtocolException(ErrorCode.FRAME_TOO_LARGE,
                    "Frame carries %d lines, the limit is %d".formatted(lines.length, MAX_LINES));
        }

        RequestLine requestLine = parseRequestLine(lines[0]);
        Map<String, String> headers = new LinkedHashMap<>();

        for (int i = 1; i < lines.length; i++) {
            String line = lines[i];
            if (line.isBlank()) {
                continue;
            }
            int colon = line.indexOf(':');
            if (colon <= 0) {
                throw new ProtocolException(ErrorCode.BAD_FRAME,
                        "Header on line %d is missing a colon".formatted(i + 1),
                        requestLine.requestId());
            }
            String name = line.substring(0, colon).trim().toLowerCase(Locale.ROOT);
            String value = unescape(line.substring(colon + 1).trim());

            if (!HEADER_NAME.matcher(name).matches()) {
                throw new ProtocolException(ErrorCode.BAD_FRAME,
                        "Header name on line %d is not valid".formatted(i + 1),
                        requestLine.requestId());
            }
            if (value.length() > MAX_HEADER_VALUE) {
                throw new ProtocolException(ErrorCode.FRAME_TOO_LARGE,
                        "Header '%s' exceeds %d characters".formatted(name, MAX_HEADER_VALUE),
                        requestLine.requestId());
            }
            // Last value wins rather than silently concatenating: a duplicated header is a client
            // bug, and merging the two would produce a value neither side intended.
            headers.put(name, value);
        }
        return new Message(requestLine.version(), requestLine.type(),
                requestLine.requestId(), headers);
    }

    private static RequestLine parseRequestLine(String line) {
        String[] parts = line.trim().split("\\s+");
        if (parts.length < 2 || parts.length > 3) {
            throw new ProtocolException(ErrorCode.BAD_FRAME,
                    "Request line must be 'VERSION TYPE [request-id]'");
        }
        if (!Message.VERSION.equals(parts[0])) {
            throw new ProtocolException(ErrorCode.BAD_VERSION,
                    "This server speaks %s".formatted(Message.VERSION));
        }
        String requestId = parts.length == 3 ? parts[2] : Message.NO_REQUEST_ID;
        return new RequestLine(parts[0], MessageType.parse(parts[1]), requestId);
    }

    private record RequestLine(String version, MessageType type, String requestId) {
    }

    // ------------------------------------------------------------------ escaping

    /** Escapes backslash, newline and carriage return so a value stays on one line. */
    static String escape(String value) {
        StringBuilder sb = new StringBuilder(value.length() + 8);
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                default -> {
                    // Any other control character is dropped rather than transmitted.
                    if (!Character.isISOControl(c)) {
                        sb.append(c);
                    }
                }
            }
        }
        return sb.toString();
    }

    static String unescape(String value) {
        if (value.indexOf('\\') < 0) {
            return value;
        }
        StringBuilder sb = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c != '\\' || i == value.length() - 1) {
                sb.append(c);
                continue;
            }
            char next = value.charAt(++i);
            switch (next) {
                case 'n' -> sb.append('\n');
                case 'r' -> sb.append('\r');
                case '\\' -> sb.append('\\');
                // An unknown escape is kept literally instead of being silently swallowed.
                default -> sb.append('\\').append(next);
            }
        }
        return sb.toString();
    }
}
