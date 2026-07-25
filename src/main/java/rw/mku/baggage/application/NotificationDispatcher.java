package rw.mku.baggage.application;

import rw.mku.baggage.domain.CaseStatus;
import rw.mku.baggage.domain.event.CaseEvent;
import rw.mku.baggage.domain.event.CaseEventListener;
import rw.mku.baggage.domain.model.BaggageCase;
import rw.mku.baggage.domain.notification.Notification;
import rw.mku.baggage.domain.notification.NotificationChannel;

import java.util.List;
import java.util.Optional;
import java.util.logging.Logger;

/**
 * Observer that turns case events into passenger and staff notifications.
 *
 * <p>Registered with the {@link rw.mku.baggage.domain.event.CaseEventPublisher} at start-up. The
 * services that cause the events know nothing about notification: adding a channel, or stopping
 * notifications altogether, changes only this class and the composition root.</p>
 *
 * <p>Every event is mapped through an exhaustive {@code switch} over the sealed
 * {@link CaseEvent} hierarchy, so a new event type cannot be added without a deliberate decision
 * about whether anyone should be told about it.</p>
 */
public final class NotificationDispatcher implements CaseEventListener {

    private static final Logger LOG = Logger.getLogger(NotificationDispatcher.class.getName());

    private final List<NotificationChannel> channels;

    public NotificationDispatcher(List<NotificationChannel> channels) {
        this.channels = List.copyOf(channels);
    }

    @Override
    public void onEvent(CaseEvent event) {
        notificationFor(event).ifPresent(this::dispatch);
    }

    private void dispatch(Notification notification) {
        for (NotificationChannel channel : channels) {
            NotificationChannel.Outcome outcome = channel.send(notification);
            if (outcome.delivered()) {
                LOG.fine(() -> "Notification %s delivered via %s"
                        .formatted(notification.kind(), outcome.channel()));
            } else if (outcome.detail().startsWith("failed")) {
                LOG.warning(() -> "Notification %s failed on %s: %s"
                        .formatted(notification.kind(), outcome.channel(), outcome.detail()));
            }
        }
    }

    /** Maps an event to the notification it should produce, if any. */
    private Optional<Notification> notificationFor(CaseEvent event) {
        return switch (event) {
            case CaseEvent.CaseRegistered registered -> Optional.of(passenger(
                    registered.baggageCase(),
                    Notification.Kind.CASE_REGISTERED,
                    Notification.Severity.INFO,
                    "Baggage case %s opened".formatted(registered.caseReference()),
                    """
                    We have opened a case for your bag and started tracing it.
                    Bag tag: %s
                    Flight: %s (%s)
                    You will be contacted as soon as the bag is located.
                    """.formatted(registered.baggageCase().bagTag().formatted(),
                            registered.baggageCase().flight().designator(),
                            registered.baggageCase().flight().route())));

            case CaseEvent.CaseStatusChanged changed -> notificationForStatus(changed);

            case CaseEvent.CaseReleased released -> Optional.of(passenger(
                    released.baggageCase(),
                    Notification.Kind.DELIVERED,
                    Notification.Severity.INFO,
                    "Bag handed over for case %s".formatted(released.caseReference()),
                    """
                    Your bag has been handed over and the case is now closed.
                    Keep this reference for any follow-up: %s
                    """.formatted(released.caseReference())));

            // Staff-only: an escalation needs a supervisor, not a message to the passenger.
            case CaseEvent.ReleaseEscalated escalated -> Optional.of(Notification.toOperations(
                    Notification.Kind.RELEASE_APPROVAL_REQUIRED,
                    Notification.Severity.WARNING,
                    "Supervisor approval required for %s".formatted(escalated.caseReference()),
                    "%s could not complete verification (missing: %s). A supervisor must approve or refuse."
                            .formatted(escalated.byUser(), escalated.missingChecks()),
                    escalated.caseReference().value()));

            case CaseEvent.CustodyChanged custodyChanged -> Optional.empty();

            case CaseEvent.ScanRecorded scanRecorded -> Optional.empty();
        };
    }

    private Optional<Notification> notificationForStatus(CaseEvent.CaseStatusChanged changed) {
        BaggageCase baggageCase = changed.baggageCase();
        return switch (changed.to()) {
            case LOCATED -> Optional.of(passenger(baggageCase,
                    Notification.Kind.BAG_LOCATED,
                    Notification.Severity.INFO,
                    "Good news: your bag has been located",
                    """
                    Your bag has been found and is being brought to the baggage service desk.
                    Case: %s
                    Bag tag: %s
                    """.formatted(baggageCase.reference(), baggageCase.bagTag().formatted())));

            case READY_FOR_RELEASE -> Optional.of(passenger(baggageCase,
                    Notification.Kind.READY_FOR_COLLECTION,
                    Notification.Severity.INFO,
                    "Your bag is ready for collection",
                    """
                    Your bag is ready. Bring photo identification and, if you still have it,
                    your baggage claim tag stub.
                    Case: %s
                    Location: %s
                    """.formatted(baggageCase.reference(), baggageCase.location().orElse("service desk"))));

            case CLOSED -> Optional.of(Notification.toOperations(
                    Notification.Kind.CUSTODY_EXCEPTION,
                    baggageCase.status() == CaseStatus.CLOSED && baggageCase.releasedAt() == null
                            ? Notification.Severity.WARNING : Notification.Severity.INFO,
                    "Case %s closed".formatted(baggageCase.reference()),
                    "Closed by %s from %s".formatted(changed.byUser(), changed.from()),
                    baggageCase.reference().value()));

            // A move into SEARCHING, IN_CUSTODY or RELEASED is internal progress; RELEASED gets
            // its own passenger notification from CaseReleased, so nothing is sent twice.
            case REPORTED, SEARCHING, IN_CUSTODY, RELEASED -> Optional.empty();
        };
    }

    private static Notification passenger(BaggageCase baggageCase, Notification.Kind kind,
                                          Notification.Severity severity, String subject, String body) {
        return Notification.toPassenger(kind, severity, subject, body,
                baggageCase.passenger().contact(), baggageCase.reference().value());
    }

    @Override
    public String listenerName() {
        return "notification-dispatcher";
    }
}
