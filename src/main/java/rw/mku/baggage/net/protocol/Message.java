package rw.mku.baggage.net.protocol;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * One protocol message: a request line and a set of headers.
 *
 * <p>Immutable, so a frame that has been parsed cannot be altered by a handler and then
 * re-inspected by another. Header names are case-insensitive on the wire (stored lower-cased)
 * because devices from different vendors capitalise differently, and arguing about it on a ramp
 * at 03:00 is not a good use of anyone's time.</p>
 *
 * <p>Typed accessors ({@link #requireInstant}, {@link #requireLong}) throw a
 * {@link ProtocolException} with {@link ErrorCode#INVALID_FIELD} rather than returning a default.
 * A scan with an unparsable timestamp must be refused, not silently stamped with "now".</p>
 *
 * @param version   protocol version string, e.g. {@code BRP/1.0}
 * @param type      message type
 * @param requestId client-generated id, {@code "-"} when not applicable
 * @param headers   lower-cased header names to values
 */
public record Message(String version, MessageType type, String requestId, Map<String, String> headers) {

    public static final String VERSION = "BRP/1.0";

    /** Absent request id on the wire. Chosen so the request line always has three tokens. */
    public static final String NO_REQUEST_ID = "-";

    private static final Pattern REQUEST_ID = Pattern.compile("^[A-Za-z0-9._:-]{8,64}$");
    private static final int MAX_HEADERS = 40;

    public Message {
        headers = Map.copyOf(headers);
    }

    // ------------------------------------------------------------------ construction

    public static Builder of(MessageType type) {
        return new Builder(type, NO_REQUEST_ID);
    }

    public static Builder of(MessageType type, String requestId) {
        return new Builder(type, requestId);
    }

    /** Convenience for a defined error reply. */
    public static Message error(ErrorCode code, String detail, String requestId) {
        return Message.of(MessageType.ERROR, requestId == null ? NO_REQUEST_ID : requestId)
                .header("code", code.name())
                .header("retryable", String.valueOf(code.retryable()))
                .header("detail", detail == null ? code.name() : detail)
                .build();
    }

    /** Mutable builder; the built message is immutable. */
    public static final class Builder {
        private final MessageType type;
        private final String requestId;
        private final Map<String, String> headers = new LinkedHashMap<>();

        private Builder(MessageType type, String requestId) {
            this.type = type;
            this.requestId = requestId;
        }

        public Builder header(String name, String value) {
            if (value != null) {
                if (headers.size() >= MAX_HEADERS) {
                    throw new ProtocolException(ErrorCode.FRAME_TOO_LARGE,
                            "A message may carry at most %d headers".formatted(MAX_HEADERS));
                }
                headers.put(name.toLowerCase(java.util.Locale.ROOT), value);
            }
            return this;
        }

        public Builder header(String name, Object value) {
            return value == null ? this : header(name, String.valueOf(value));
        }

        public Message build() {
            return new Message(VERSION, type, requestId, headers);
        }
    }

    // ------------------------------------------------------------------ accessors

    public Optional<String> header(String name) {
        return Optional.ofNullable(headers.get(name.toLowerCase(java.util.Locale.ROOT)))
                .filter(value -> !value.isBlank());
    }

    public String requireHeader(String name) {
        return header(name).orElseThrow(() -> new ProtocolException(ErrorCode.MISSING_FIELD,
                "Header '%s' is required for %s".formatted(name, type), requestId));
    }

    public String headerOrDefault(String name, String fallback) {
        return header(name).orElse(fallback);
    }

    public long requireLong(String name) {
        String raw = requireHeader(name);
        try {
            return Long.parseLong(raw.trim());
        } catch (NumberFormatException e) {
            throw new ProtocolException(ErrorCode.INVALID_FIELD,
                    "Header '%s' must be a whole number".formatted(name), requestId);
        }
    }

    public Optional<Long> optionalLong(String name) {
        return header(name).map(raw -> {
            try {
                return Long.parseLong(raw.trim());
            } catch (NumberFormatException e) {
                throw new ProtocolException(ErrorCode.INVALID_FIELD,
                        "Header '%s' must be a whole number".formatted(name), requestId);
            }
        });
    }

    /** Parses an ISO-8601 instant, e.g. {@code 2026-07-25T09:14:02Z}. */
    public Instant requireInstant(String name) {
        String raw = requireHeader(name);
        try {
            return Instant.parse(raw.trim());
        } catch (java.time.format.DateTimeParseException e) {
            throw new ProtocolException(ErrorCode.INVALID_FIELD,
                    "Header '%s' must be an ISO-8601 UTC instant".formatted(name), requestId);
        }
    }

    public Optional<Instant> optionalInstant(String name) {
        return header(name).map(raw -> {
            try {
                return Instant.parse(raw.trim());
            } catch (java.time.format.DateTimeParseException e) {
                throw new ProtocolException(ErrorCode.INVALID_FIELD,
                        "Header '%s' must be an ISO-8601 UTC instant".formatted(name), requestId);
            }
        });
    }

    public boolean booleanHeader(String name, boolean fallback) {
        return header(name).map(raw -> switch (raw.trim().toLowerCase(java.util.Locale.ROOT)) {
            case "true", "yes", "1" -> true;
            case "false", "no", "0" -> false;
            default -> throw new ProtocolException(ErrorCode.INVALID_FIELD,
                    "Header '%s' must be true or false".formatted(name), requestId);
        }).orElse(fallback);
    }

    public boolean hasRequestId() {
        return requestId != null && !NO_REQUEST_ID.equals(requestId);
    }

    /**
     * The idempotency key, validated.
     *
     * @throws ProtocolException when a mutating request arrives without a usable key, since
     *                           without one a retry could not be told apart from a new action
     */
    public String requireRequestId() {
        if (!hasRequestId()) {
            throw new ProtocolException(ErrorCode.MISSING_FIELD,
                    "%s requires a request id for idempotency".formatted(type));
        }
        if (!REQUEST_ID.matcher(requestId).matches()) {
            throw new ProtocolException(ErrorCode.INVALID_FIELD,
                    "Request id must be 8-64 characters of letters, digits, dot, colon, hyphen "
                            + "or underscore", NO_REQUEST_ID);
        }
        return requestId;
    }

    public ErrorCode errorCode() {
        return header("code").map(name -> {
            try {
                return ErrorCode.valueOf(name);
            } catch (IllegalArgumentException e) {
                return ErrorCode.INTERNAL_ERROR;
            }
        }).orElse(ErrorCode.INTERNAL_ERROR);
    }

    /** Compact single-line form for logs. Header values are truncated, never dumped whole. */
    public String describe() {
        StringBuilder sb = new StringBuilder(type.name());
        sb.append(" req=").append(requestId);
        headers.forEach((name, value) -> {
            if (!"password".equals(name) && !"token".equals(name)) {
                sb.append(' ').append(name).append('=')
                        .append(value.length() > 40 ? value.substring(0, 37) + "..." : value);
            } else {
                sb.append(' ').append(name).append("=<redacted>");
            }
        });
        return sb.toString();
    }

    @Override
    public String toString() {
        return describe();
    }
}
