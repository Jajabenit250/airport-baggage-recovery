package rw.mku.baggage.domain.model;

import rw.mku.baggage.domain.exception.ValidationException;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * IATA baggage licence plate: a ten-digit number printed on the bag tag.
 *
 * <p>Layout is {@code L AAA NNNNNN} — one leading digit, a three-digit airline numeric code and
 * a six-digit serial. Validating here rather than in each caller means an invalid tag simply
 * cannot exist as a {@code BagTag} instance: the TCP server, the Swing form and the servlet all
 * inherit the same guarantee from the type, and nothing downstream needs to re-check it.</p>
 *
 * @param value the normalised ten-digit licence plate
 */
public record BagTag(String value) implements Comparable<BagTag> {

    private static final Pattern PATTERN = Pattern.compile("^\\d{10}$");

    public BagTag {
        if (value == null || value.isBlank()) {
            throw ValidationException.of("bagTag", "is required");
        }
        // Operators habitually type the tag with spaces or dashes copied off the printed label.
        value = value.replaceAll("[\\s-]", "").toUpperCase(Locale.ROOT);
        if (!PATTERN.matcher(value).matches()) {
            throw ValidationException.of("bagTag",
                    "must be a 10-digit IATA licence plate (received '" + value + "')");
        }
    }

    public static BagTag of(String raw) {
        return new BagTag(raw);
    }

    /** Three-digit numeric airline code embedded in the licence plate. */
    public String airlineCode() {
        return value.substring(1, 4);
    }

    /** Six-digit per-airline serial number. */
    public String serial() {
        return value.substring(4);
    }

    /** Grouped rendering used by the UIs: {@code 0 731 402118}. */
    public String formatted() {
        return "%s %s %s".formatted(value.charAt(0), airlineCode(), serial());
    }

    @Override
    public int compareTo(BagTag other) {
        return value.compareTo(other.value);
    }

    @Override
    public String toString() {
        return value;
    }
}
