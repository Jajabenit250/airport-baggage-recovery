package rw.mku.baggage.domain.exception;

/** Raised when a lookup by identifier finds nothing and the caller required a result. */
public class EntityNotFoundException extends DomainException {

    private final String entity;
    private final String identifier;

    public EntityNotFoundException(String entity, Object identifier) {
        super("NOT_FOUND", "%s %s was not found".formatted(entity, identifier));
        this.entity = entity;
        this.identifier = String.valueOf(identifier);
    }

    public String entity() {
        return entity;
    }

    public String identifier() {
        return identifier;
    }
}
