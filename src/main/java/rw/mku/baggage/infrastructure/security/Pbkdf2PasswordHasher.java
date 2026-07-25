package rw.mku.baggage.infrastructure.security;

import rw.mku.baggage.application.security.PasswordHasher;
import rw.mku.baggage.domain.model.PasswordHash;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.security.spec.InvalidKeySpecException;
import java.util.Arrays;
import java.util.Base64;

/**
 * PBKDF2-HMAC-SHA256 password hashing, salted per user.
 *
 * <p>Stored form: {@code pbkdf2-sha256$<iterations>$<salt-b64>$<hash-b64>}. Embedding the
 * iteration count and the salt in the record is what allows the work factor to be raised later
 * without invalidating existing accounts — {@link #needsUpgrade} spots the old parameters and the
 * authentication service re-hashes on the next successful sign-in.</p>
 *
 * <p>Three details are security-relevant rather than cosmetic:</p>
 * <ul>
 *   <li>{@link MessageDigest#isEqual} compares the derived keys in constant time, so an attacker
 *       cannot recover a hash byte by byte from response timing.</li>
 *   <li>The password {@code char[]} and every derived byte array are wiped in a {@code finally}
 *       block. Passwords are taken as {@code char[]} rather than {@code String} precisely so that
 *       they can be cleared instead of lingering in the string pool until GC.</li>
 *   <li>A malformed stored value returns {@code false} instead of throwing, so a corrupted row
 *       is indistinguishable from a wrong password.</li>
 * </ul>
 */
public final class Pbkdf2PasswordHasher implements PasswordHasher {

    public static final String ALGORITHM_TAG = "pbkdf2-sha256";
    private static final String JCE_ALGORITHM = "PBKDF2WithHmacSHA256";

    /** OWASP-aligned default work factor; raise it, never lower it. */
    public static final int DEFAULT_ITERATIONS = 210_000;
    private static final int SALT_BYTES = 16;
    private static final int KEY_BITS = 256;

    private final int iterations;
    private final SecureRandom random = new SecureRandom();

    public Pbkdf2PasswordHasher() {
        this(DEFAULT_ITERATIONS);
    }

    public Pbkdf2PasswordHasher(int iterations) {
        if (iterations < 10_000) {
            throw new IllegalArgumentException("PBKDF2 iterations must be at least 10000");
        }
        this.iterations = iterations;
    }

    @Override
    public PasswordHash hash(char[] password) {
        requirePassword(password);
        byte[] salt = new byte[SALT_BYTES];
        random.nextBytes(salt);
        byte[] derived = derive(password, salt, iterations);
        try {
            return new PasswordHash("%s$%d$%s$%s".formatted(
                    ALGORITHM_TAG, iterations,
                    Base64.getEncoder().encodeToString(salt),
                    Base64.getEncoder().encodeToString(derived)));
        } finally {
            Arrays.fill(derived, (byte) 0);
        }
    }

    @Override
    public boolean matches(char[] candidate, PasswordHash stored) {
        if (candidate == null || candidate.length == 0 || stored == null) {
            return false;
        }
        Parts parts;
        try {
            parts = Parts.parse(stored.encoded());
        } catch (RuntimeException e) {
            return false; // Corrupted verifier: fail closed, and do not leak why.
        }
        byte[] derived = derive(candidate, parts.salt(), parts.iterations());
        try {
            return MessageDigest.isEqual(derived, parts.hash());
        } finally {
            Arrays.fill(derived, (byte) 0);
            Arrays.fill(parts.hash(), (byte) 0);
        }
    }

    @Override
    public boolean needsUpgrade(PasswordHash stored) {
        try {
            Parts parts = Parts.parse(stored.encoded());
            return !ALGORITHM_TAG.equals(parts.algorithm()) || parts.iterations() < iterations;
        } catch (RuntimeException e) {
            return true;
        }
    }

    public int iterations() {
        return iterations;
    }

    private static void requirePassword(char[] password) {
        if (password == null || password.length < 8) {
            throw new IllegalArgumentException("Password must be at least 8 characters");
        }
        if (password.length > 256) {
            // Bounded input: PBKDF2 cost is linear in password length, so cap it.
            throw new IllegalArgumentException("Password must be at most 256 characters");
        }
    }

    private static byte[] derive(char[] password, byte[] salt, int iterations) {
        PBEKeySpec spec = new PBEKeySpec(password, salt, iterations, KEY_BITS);
        try {
            return SecretKeyFactory.getInstance(JCE_ALGORITHM).generateSecret(spec).getEncoded();
        } catch (NoSuchAlgorithmException | InvalidKeySpecException e) {
            throw new IllegalStateException("PBKDF2 is unavailable in this JVM", e);
        } finally {
            spec.clearPassword();
        }
    }

    private record Parts(String algorithm, int iterations, byte[] salt, byte[] hash) {

        static Parts parse(String encoded) {
            String[] segments = encoded.split("\\$");
            if (segments.length != 4) {
                throw new IllegalArgumentException("malformed verifier");
            }
            return new Parts(segments[0],
                    Integer.parseInt(segments[1]),
                    Base64.getDecoder().decode(segments[2]),
                    Base64.getDecoder().decode(segments[3]));
        }
    }
}
