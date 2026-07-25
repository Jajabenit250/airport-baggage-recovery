package rw.mku.baggage.domain.notification;

import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiConsumer;

/**
 * Passenger SMS channel, restricted to the few events worth interrupting someone for.
 *
 * <p>Bodies are hard-truncated to a single segment. An SMS gateway that silently splits a long
 * message bills per segment and can reorder the parts, so the channel would rather send a short
 * message with the case reference than a fragmented one.</p>
 */
public final class SmsNotificationChannel extends NotificationChannel {

    private static final int MAX_SEGMENT = 160;

    /** Only these events justify an SMS; everything else stays on e-mail and the dashboard. */
    private static final Set<Notification.Kind> URGENT = EnumSet.of(
            Notification.Kind.BAG_LOCATED,
            Notification.Kind.READY_FOR_COLLECTION,
            Notification.Kind.OUT_FOR_DELIVERY,
            Notification.Kind.DELIVERED);

    private final BiConsumer<String, String> gateway;

    public SmsNotificationChannel(BiConsumer<String, String> gateway) {
        super("sms");
        this.gateway = gateway;
    }

    @Override
    protected boolean supports(Notification notification) {
        return !notification.isForStaff() && URGENT.contains(notification.kind());
    }

    @Override
    protected Optional<String> resolveAddress(Notification notification) {
        return notification.passengerContact().flatMap(c -> c.phoneNumber());
    }

    @Override
    protected String render(Notification notification) {
        String text = "%s: %s".formatted(notification.caseRef(), notification.subject());
        return text.length() <= MAX_SEGMENT ? text : text.substring(0, MAX_SEGMENT - 1) + "…";
    }

    @Override
    protected void transmit(String address, String payload, Notification notification) {
        gateway.accept(address.replaceAll("[^+0-9]", ""), payload);
    }
}
