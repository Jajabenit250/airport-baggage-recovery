package rw.mku.baggage.domain.model;

import rw.mku.baggage.domain.exception.ValidationException;

import java.time.LocalDate;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Human-facing case identifier such as {@code KGL-2026-000173}.
 *
 * <p>Deliberately separate from the database surrogate key. The reference is what passengers
 * quote on the phone and what appears on receipts, so it must stay stable and readable; the
 * numeric id stays an internal detail that never leaks into a UI or a protocol frame.</p>
 *
 * @param value station code, year and zero-padded sequence
 */
public record CaseReference(String value) implements Comparable<CaseReference> {

    private static final Pattern PATTERN = Pattern.compile("^[A-Z]{3}-\\d{4}-\\d{6}$");

    public CaseReference {
        if (value == null || value.isBlank()) {
            throw ValidationException.of("caseReference", "is required");
        }
        value = value.trim().toUpperCase(Locale.ROOT);
        if (!PATTERN.matcher(value).matches()) {
            throw ValidationException.of("caseReference",
                    "must look like KGL-2026-000123 (received '" + value + "')");
        }
    }

    public static CaseReference of(String raw) {
        return new CaseReference(raw);
    }

    /** Builds the next reference for a station from a monotonically increasing sequence value. */
    public static CaseReference generate(String stationCode, LocalDate on, long sequence) {
        if (stationCode == null || !stationCode.matches("(?i)^[a-z]{3}$")) {
            throw ValidationException.of("stationCode", "must be a 3-letter IATA station code");
        }
        if (sequence < 0 || sequence > 999_999) {
            throw ValidationException.of("sequence", "must be between 0 and 999999");
        }
        return new CaseReference("%s-%d-%06d".formatted(
                stationCode.toUpperCase(Locale.ROOT), on.getYear(), sequence));
    }

    public String stationCode() {
        return value.substring(0, 3);
    }

    public int year() {
        return Integer.parseInt(value.substring(4, 8));
    }

    @Override
    public int compareTo(CaseReference other) {
        return value.compareTo(other.value);
    }

    @Override
    public String toString() {
        return value;
    }
}
