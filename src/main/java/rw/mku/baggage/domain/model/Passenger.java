package rw.mku.baggage.domain.model;

import rw.mku.baggage.domain.exception.ValidationException;

import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * The person the bag belongs to.
 *
 * <p>The record is immutable and self-validating; corrections produce a new instance through
 * {@link #withContact(ContactInfo)} so an audit row can always name the before and after value.
 * As with {@link ContactInfo}, {@link #toString()} is masked so passenger identity does not
 * reach ordinary logs.</p>
 *
 * @param id             surrogate key, null until persisted
 * @param fullName       name as printed on the travel document
 * @param recordLocator  six-character PNR / booking reference
 * @param contact        reachable contact details
 * @param documentSuffix last three characters of the ID or passport used for verification
 */
public record Passenger(Long id,
                        String fullName,
                        String recordLocator,
                        ContactInfo contact,
                        String documentSuffix) {

    private static final Pattern PNR = Pattern.compile("^[A-Z0-9]{5,8}$");
    private static final Pattern NAME = Pattern.compile("^[\\p{L}][\\p{L}\\p{M}'. -]{1,79}$");

    public Passenger {
        var errors = new ValidationException.Collector();
        fullName = fullName == null ? null : fullName.trim().replaceAll("\\s{2,}", " ");
        recordLocator = recordLocator == null ? null : recordLocator.trim().toUpperCase(Locale.ROOT);
        documentSuffix = documentSuffix == null ? null : documentSuffix.trim().toUpperCase(Locale.ROOT);

        errors.check(fullName != null && NAME.matcher(fullName).matches(),
                "fullName", "must be 2-80 letters, spaces, apostrophes or hyphens");
        errors.check(recordLocator != null && PNR.matcher(recordLocator).matches(),
                "recordLocator", "must be a 5-8 character booking reference");
        errors.check(contact != null, "contact", "is required");
        errors.check(documentSuffix == null || documentSuffix.matches("^[A-Z0-9]{3,4}$"),
                "documentSuffix", "must be the last 3-4 characters of the travel document");
        errors.throwIfInvalid("Passenger");
    }

    public static Passenger newPassenger(String fullName, String recordLocator,
                                         ContactInfo contact, String documentSuffix) {
        return new Passenger(null, fullName, recordLocator, contact, documentSuffix);
    }

    public Optional<Long> identity() {
        return Optional.ofNullable(id);
    }

    public Optional<String> verificationSuffix() {
        return Optional.ofNullable(documentSuffix);
    }

    public Passenger withId(long assignedId) {
        return new Passenger(assignedId, fullName, recordLocator, contact, documentSuffix);
    }

    public Passenger withContact(ContactInfo updated) {
        return new Passenger(id, fullName, recordLocator, updated, documentSuffix);
    }

    /** Surname-first display used in tables: {@code MUKAMANA, Alice}. */
    public String displayName() {
        int lastSpace = fullName.lastIndexOf(' ');
        if (lastSpace < 0) {
            return fullName.toUpperCase(Locale.ROOT);
        }
        return fullName.substring(lastSpace + 1).toUpperCase(Locale.ROOT)
                + ", " + fullName.substring(0, lastSpace);
    }

    /** Initials only — safe for logs and for the dashboard's non-privileged views. */
    public String initials() {
        StringBuilder sb = new StringBuilder();
        for (String part : fullName.split("\\s+")) {
            if (!part.isEmpty()) {
                sb.append(Character.toUpperCase(part.charAt(0)));
            }
        }
        return sb.toString();
    }

    @Override
    public String toString() {
        return "Passenger[id=%s, name=%s, pnr=%s]".formatted(id, initials(), recordLocator);
    }
}
