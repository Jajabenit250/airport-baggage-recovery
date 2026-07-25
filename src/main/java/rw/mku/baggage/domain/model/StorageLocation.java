package rw.mku.baggage.domain.model;

import rw.mku.baggage.domain.exception.ValidationException;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * A physical place a bag can be: a terminal desk, a storage rack, a courier vehicle.
 *
 * <p>Every custody transfer names one, so "where is the bag" is always answerable from the
 * custody chain alone without joining scan noise.</p>
 *
 * @param code     short unique code, e.g. {@code T1-STORE-A3}
 * @param terminal terminal or facility the location belongs to
 * @param zone     functional zone: DESK, STORE, BELT, VEHICLE, HANDOVER
 * @param label    human description shown in the UIs
 * @param secure   true when the zone is access-controlled and CCTV covered
 */
public record StorageLocation(String code, String terminal, String zone, String label, boolean secure) {

    private static final Pattern CODE = Pattern.compile("^[A-Z0-9][A-Z0-9-]{2,23}$");

    public StorageLocation {
        var errors = new ValidationException.Collector();
        code = code == null ? null : code.trim().toUpperCase(Locale.ROOT);
        terminal = terminal == null ? null : terminal.trim();
        zone = zone == null ? null : zone.trim().toUpperCase(Locale.ROOT);
        label = label == null ? null : label.trim();

        errors.check(code != null && CODE.matcher(code).matches(),
                "code", "must be 3-24 upper-case characters, digits or hyphens");
        errors.check(terminal != null && !terminal.isBlank(), "terminal", "is required");
        errors.check(zone != null && zone.matches("^[A-Z]{3,12}$"),
                "zone", "must be 3-12 letters such as DESK, STORE, BELT or VEHICLE");
        errors.check(label != null && label.length() <= 120, "label",
                "is required and must be at most 120 characters");
        errors.throwIfInvalid("Storage location");
    }

    public boolean isVehicle() {
        return "VEHICLE".equals(zone);
    }

    /** Bags awaiting release must sit in a secure zone; the release policy enforces this. */
    public boolean suitableForOvernightStorage() {
        return secure && ("STORE".equals(zone) || "DESK".equals(zone));
    }

    @Override
    public String toString() {
        return code + " (" + label + ")";
    }
}
