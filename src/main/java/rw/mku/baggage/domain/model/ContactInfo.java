package rw.mku.baggage.domain.model;

import rw.mku.baggage.domain.exception.ValidationException;

import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Passenger contact details.
 *
 * <p>{@link #toString()} is masked. Passenger contact data is exactly the "sensitive data must
 * not be written to ordinary logs" category from the brief, and the easiest way to leak it is an
 * innocent {@code log.info("case " + c)}. Masking at the type level means the safe behaviour is
 * the default one; the full values are only reachable through the explicit accessors used by the
 * repository and the verification screen.</p>
 *
 * @param email          reachable e-mail address, optional when only a phone is known
 * @param phone          E.164-ish contact number
 * @param deliveryAddress where a recovered bag should be couriered, may be absent
 */
public record ContactInfo(String email, String phone, String deliveryAddress) {

    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s.]+(\\.[^@\\s.]+)+$");
    private static final Pattern PHONE = Pattern.compile("^\\+?[0-9][0-9\\s()-]{6,19}$");

    public ContactInfo {
        var errors = new ValidationException.Collector();
        email = normalise(email);
        phone = normalise(phone);
        deliveryAddress = normalise(deliveryAddress);

        if (email == null && phone == null) {
            errors.reject("contact", "requires at least an e-mail address or a phone number");
        }
        if (email != null) {
            email = email.toLowerCase(Locale.ROOT);
            errors.check(EMAIL.matcher(email).matches(), "email", "is not a valid address");
            errors.check(email.length() <= 160, "email", "must be at most 160 characters");
        }
        if (phone != null) {
            errors.check(PHONE.matcher(phone).matches(), "phone", "is not a valid phone number");
        }
        if (deliveryAddress != null) {
            errors.check(deliveryAddress.length() <= 400, "deliveryAddress",
                    "must be at most 400 characters");
        }
        errors.throwIfInvalid("Contact information");
    }

    private static String normalise(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    public Optional<String> emailAddress() {
        return Optional.ofNullable(email);
    }

    public Optional<String> phoneNumber() {
        return Optional.ofNullable(phone);
    }

    public Optional<String> address() {
        return Optional.ofNullable(deliveryAddress);
    }

    public boolean canReceiveHomeDelivery() {
        return deliveryAddress != null;
    }

    /** Masked form safe to place in logs and audit details. */
    public String masked() {
        return "ContactInfo[email=%s, phone=%s, address=%s]".formatted(
                mask(email, 2), maskTail(phone, 3), deliveryAddress == null ? "absent" : "present");
    }

    private static String mask(String value, int visiblePrefix) {
        if (value == null) {
            return "absent";
        }
        int at = value.indexOf('@');
        String local = at > 0 ? value.substring(0, at) : value;
        String rest = at > 0 ? value.substring(at) : "";
        if (local.length() <= visiblePrefix) {
            return "*".repeat(local.length()) + rest;
        }
        return local.substring(0, visiblePrefix) + "*".repeat(local.length() - visiblePrefix) + rest;
    }

    private static String maskTail(String value, int visibleSuffix) {
        if (value == null) {
            return "absent";
        }
        String digits = value.replaceAll("\\D", "");
        if (digits.length() <= visibleSuffix) {
            return "*".repeat(digits.length());
        }
        return "*".repeat(digits.length() - visibleSuffix) + digits.substring(digits.length() - visibleSuffix);
    }

    @Override
    public String toString() {
        return masked();
    }
}
