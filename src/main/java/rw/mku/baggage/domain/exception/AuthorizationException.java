package rw.mku.baggage.domain.exception;

import rw.mku.baggage.domain.Permission;

/**
 * Raised when an authenticated principal lacks the permission an operation requires.
 *
 * <p>The message names the permission but never the caller's full rights: telling a probing
 * client exactly what it does hold is a disclosure this system does not need to make.</p>
 */
public class AuthorizationException extends DomainException {

    private final Permission required;

    public AuthorizationException(Permission required) {
        super("NOT_AUTHORISED", "Operation requires the %s permission".formatted(required));
        this.required = required;
    }

    public AuthorizationException(String message) {
        super("NOT_AUTHORISED", message);
        this.required = null;
    }

    public Permission required() {
        return required;
    }
}
