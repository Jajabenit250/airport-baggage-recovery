package rw.mku.baggage.application;

import rw.mku.baggage.domain.model.AuditEvent;
import rw.mku.baggage.domain.repository.AuditEventRepository;
import rw.mku.baggage.infrastructure.logging.CorrelationId;

import java.time.Instant;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Writes audit rows on behalf of the services.
 *
 * <p>Always called from inside the caller's transaction, so the audit row and the change it
 * describes commit or roll back together. That is the difference between an audit trail and a
 * log file: a log line survives a rollback and then lies about what happened.</p>
 *
 * <p>Details are written through {@link #safeDetail}, which truncates and strips control
 * characters. Audit detail often quotes user input, and an audit record that can be forged by
 * embedding a newline is not evidence.</p>
 */
public final class AuditTrail {

    private static final Logger LOG = Logger.getLogger(AuditTrail.class.getName());
    private static final int MAX_DETAIL = 1000;

    private final AuditEventRepository repository;

    public AuditTrail(AuditEventRepository repository) {
        this.repository = repository;
    }

    public void recordSuccess(Long actorId, String actorName, String action,
                              String entityType, String entityId, String detail) {
        write(AuditEvent.success(actorId, actorName, action, entityType, entityId,
                safeDetail(detail), CorrelationId.current().orElse(null)));
    }

    public void recordDenied(Long actorId, String actorName, String action,
                             String entityType, String entityId, String detail) {
        write(AuditEvent.denied(actorId, actorName, action, entityType, entityId,
                safeDetail(detail), CorrelationId.current().orElse(null)));
    }

    public void recordFailure(Long actorId, String actorName, String action,
                              String entityType, String entityId, String detail) {
        write(new AuditEvent(null, Instant.now(), actorId, actorName, action, entityType,
                entityId, AuditEvent.Outcome.FAILED, safeDetail(detail),
                CorrelationId.current().orElse(null)));
    }

    /** Action taken by the system itself, e.g. an automatic escalation. */
    public void recordSystem(String action, String entityType, String entityId, String detail) {
        recordSuccess(null, "system", action, entityType, entityId, detail);
    }

    private void write(AuditEvent event) {
        try {
            repository.save(event);
        } catch (RuntimeException e) {
            // Deliberately not swallowed silently: an audit write that fails must be visible,
            // and letting it propagate rolls back the action it was meant to record.
            LOG.log(Level.SEVERE, "Audit write failed for action " + event.action(), e);
            throw e;
        }
    }

    /** Truncates and strips control characters so a detail string cannot forge an audit entry. */
    static String safeDetail(String detail) {
        if (detail == null) {
            return null;
        }
        String cleaned = detail.replaceAll("\\p{Cntrl}", " ").trim();
        return cleaned.length() <= MAX_DETAIL ? cleaned : cleaned.substring(0, MAX_DETAIL - 1) + "…";
    }
}
