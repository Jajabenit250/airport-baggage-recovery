package rw.mku.baggage.domain.notification;

import rw.mku.baggage.domain.model.ContactInfo;
import rw.mku.baggage.domain.exception.ValidationException;

import java.time.Instant;
import java.util.Optional;

/**
 * A message the system wants to deliver to a passenger or to operations staff.
 *
 * <p>Channel-neutral by design: the notification says <em>what</em> happened and how urgent it
 * is, and each {@link NotificationChannel} decides how to render it. Adding a push channel later
 * therefore touches no producer.</p>
 *
 * @param kind      what the notification is about
 * @param severity  how loudly it should be delivered
 * @param subject   one-line summary
 * @param body      full text
 * @param recipient passenger contact details, absent for staff-only notifications
 * @param caseRef   case the notification concerns
 * @param raisedAt  when it was produced
 */
public record Notification(Kind kind,
                           Severity severity,
                           String subject,
                           String body,
                           ContactInfo recipient,
                           String caseRef,
                           Instant raisedAt) {

    public enum Kind {
        CASE_REGISTERED, BAG_LOCATED, READY_FOR_COLLECTION, OUT_FOR_DELIVERY,
        DELIVERED, SEARCH_OVERDUE, CUSTODY_EXCEPTION, RELEASE_APPROVAL_REQUIRED
    }

    public enum Severity { INFO, WARNING, CRITICAL }

    public Notification {
        var errors = new ValidationException.Collector();
        errors.check(kind != null, "kind", "is required");
        errors.check(severity != null, "severity", "is required");
        errors.check(subject != null && !subject.isBlank() && subject.length() <= 140,
                "subject", "is required and must be at most 140 characters");
        errors.check(body != null && !body.isBlank() && body.length() <= 2000,
                "body", "is required and must be at most 2000 characters");
        errors.check(raisedAt != null, "raisedAt", "is required");
        errors.throwIfInvalid("Notification");
    }

    public static Notification toPassenger(Kind kind, Severity severity, String subject,
                                           String body, ContactInfo recipient, String caseRef) {
        return new Notification(kind, severity, subject, body, recipient, caseRef, Instant.now());
    }

    public static Notification toOperations(Kind kind, Severity severity, String subject,
                                            String body, String caseRef) {
        return new Notification(kind, severity, subject, body, null, caseRef, Instant.now());
    }

    public Optional<ContactInfo> passengerContact() {
        return Optional.ofNullable(recipient);
    }

    public boolean isForStaff() {
        return recipient == null;
    }
}
