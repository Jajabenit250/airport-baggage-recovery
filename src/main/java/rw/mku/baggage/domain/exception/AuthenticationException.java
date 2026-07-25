package rw.mku.baggage.domain.exception;

/**
 * Raised when credentials are rejected.
 *
 * <p>The message is deliberately uniform ("invalid username or password") whether the account
 * does not exist, is disabled, or the password was wrong. Distinguishing them would let anyone
 * enumerate valid usernames by reading the error text. The audit trail records the real reason;
 * the caller does not get it.</p>
 */
public class AuthenticationException extends DomainException {

    public static final String GENERIC_MESSAGE = "Invalid username or password";

    public AuthenticationException() {
        super("AUTHENTICATION_FAILED", GENERIC_MESSAGE);
    }

    /** For conditions the user genuinely needs to act on, such as a temporary lockout. */
    public AuthenticationException(String message) {
        super("AUTHENTICATION_FAILED", message);
    }
}
