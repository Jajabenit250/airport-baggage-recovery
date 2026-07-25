package rw.mku.baggage.domain.exception;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Raised when supplied data fails a domain invariant.
 *
 * <p>Carries per-field messages so the Swing form can highlight the offending inputs and the
 * servlet can re-render the form with inline errors, instead of every boundary re-deriving what
 * went wrong from one flattened string.</p>
 */
public class ValidationException extends DomainException {

    private final Map<String, String> fieldErrors;

    public ValidationException(String message) {
        this(message, Map.of());
    }

    public ValidationException(String message, Map<String, String> fieldErrors) {
        super("VALIDATION_FAILED", message);
        this.fieldErrors = Map.copyOf(fieldErrors);
    }

    public static ValidationException of(String field, String message) {
        return new ValidationException(field + ": " + message, Map.of(field, message));
    }

    public Map<String, String> fieldErrors() {
        return fieldErrors;
    }

    /** Accumulates field errors and throws once, so a form reports every problem in one pass. */
    public static final class Collector {

        private final Map<String, String> errors = new LinkedHashMap<>();

        public Collector check(boolean condition, String field, String message) {
            if (!condition) {
                errors.putIfAbsent(field, message);
            }
            return this;
        }

        public Collector reject(String field, String message) {
            errors.putIfAbsent(field, message);
            return this;
        }

        public boolean hasErrors() {
            return !errors.isEmpty();
        }

        public Map<String, String> errors() {
            return Map.copyOf(errors);
        }

        public void throwIfInvalid(String what) {
            if (!errors.isEmpty()) {
                String summary = errors.entrySet().stream()
                        .map(e -> e.getKey() + " " + e.getValue())
                        .collect(Collectors.joining("; "));
                throw new ValidationException(what + " is invalid: " + summary, errors);
            }
        }
    }
}
