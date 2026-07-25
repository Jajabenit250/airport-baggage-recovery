package rw.mku.baggage.domain.notification;

import java.util.Optional;
import java.util.function.BiConsumer;

/**
 * Passenger e-mail channel.
 *
 * <p>The actual transport is injected as a {@code BiConsumer<address, payload>}: in production it
 * is an SMTP relay, in the demonstration build it appends to the outbox file, and in tests it is
 * a lambda that records the call. That keeps this class free of any I/O dependency and makes
 * "was the passenger told?" a straightforward assertion.</p>
 */
public final class EmailNotificationChannel extends NotificationChannel {

    private final String fromAddress;
    private final BiConsumer<String, String> transport;

    public EmailNotificationChannel(String fromAddress, BiConsumer<String, String> transport) {
        super("email");
        this.fromAddress = fromAddress;
        this.transport = transport;
    }

    @Override
    protected boolean supports(Notification notification) {
        // Staff-only alerts belong on the dashboard, not in a passenger's inbox.
        return !notification.isForStaff();
    }

    @Override
    protected Optional<String> resolveAddress(Notification notification) {
        return notification.passengerContact().flatMap(c -> c.emailAddress());
    }

    @Override
    protected String render(Notification notification) {
        return """
                From: %s
                Subject: [%s] %s

                %s

                Reference this case as %s in any correspondence.
                This is an automated message from the baggage recovery service.
                """.formatted(fromAddress, notification.severity(), notification.subject(),
                notification.body(), notification.caseRef());
    }

    @Override
    protected void transmit(String address, String payload, Notification notification) {
        transport.accept(address, payload);
    }
}
