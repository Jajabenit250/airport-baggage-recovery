package rw.mku.baggage.domain.model;

import rw.mku.baggage.domain.exception.ValidationException;

/**
 * An encoded password verifier, never a password.
 *
 * <p>The stored form is {@code pbkdf2-sha256$<iterations>$<salt-b64>$<hash-b64>}. The domain
 * treats it as opaque — only the infrastructure hasher can read the parts — and
 * {@link #toString()} redacts, so a hash cannot be leaked into a log line or an audit detail
 * by accident.</p>
 *
 * @param encoded the algorithm-tagged, salted verifier
 */
public record PasswordHash(String encoded) {

    public PasswordHash {
        if (encoded == null || encoded.isBlank()) {
            throw ValidationException.of("passwordHash", "is required");
        }
        if (encoded.chars().filter(c -> c == '$').count() != 3) {
            throw ValidationException.of("passwordHash",
                    "must use the algorithm$iterations$salt$hash encoding");
        }
    }

    /** Algorithm tag, used to detect and upgrade legacy encodings. */
    public String algorithm() {
        return encoded.substring(0, encoded.indexOf('$'));
    }

    @Override
    public String toString() {
        return "PasswordHash[" + algorithm() + ", redacted]";
    }
}
