package rw.mku.baggage.application.security;

import rw.mku.baggage.domain.model.PasswordHash;

/**
 * Port for turning a password into a verifier and checking one again.
 *
 * <p>The application layer depends on this interface, never on a concrete algorithm, so
 * upgrading the work factor — or moving to a different KDF entirely — does not touch a single
 * service. The implementation lives in {@code infrastructure.security}.</p>
 */
public interface PasswordHasher {

    /** Hashes a password with a fresh random salt. */
    PasswordHash hash(char[] password);

    /**
     * Verifies a candidate password against a stored verifier.
     *
     * <p>Implementations must compare in constant time and must return {@code false} rather than
     * throwing for a malformed stored value, so a corrupted row cannot be distinguished from a
     * wrong password by timing or by exception.</p>
     */
    boolean matches(char[] candidate, PasswordHash stored);

    /**
     * True when the stored verifier was produced with weaker parameters than the current policy,
     * so the caller can transparently re-hash on the next successful login.
     */
    boolean needsUpgrade(PasswordHash stored);
}
