package rw.mku.baggage.domain.notification;

import java.util.Optional;

/**
 * Abstract base for every delivery channel, implemented as a template method.
 *
 * <p>{@link #send(Notification)} is {@code final} and owns the invariant part of delivering a
 * message: check the channel is willing, resolve an address, render, transmit, and turn any
 * transport failure into an {@link Outcome} instead of an exception that could abort a custody
 * transaction. Subclasses supply only the three varying steps. Notification delivery is
 * best-effort by contract — a courier's bag movement must not roll back because an SMS gateway
 * was down.</p>
 *
 * <h2>Why inheritance here and composition elsewhere</h2>
 * <p>Channels genuinely share an algorithm and differ only in three narrow steps, so an abstract
 * class removes real duplication and cannot be assembled wrongly. The policies in
 * {@code domain.policy} are the opposite case: they share no algorithm, need to vary per station
 * at runtime and are combined with each other, so they are interfaces held by composition. The
 * rule applied throughout this project is "inherit a shared algorithm, compose a varying
 * decision".</p>
 */
public abstract class NotificationChannel {

    /** Result of an attempted delivery. Never thrown — always returned. */
    public record Outcome(boolean delivered, String channel, String detail) {

        public static Outcome delivered(String channel, String detail) {
            return new Outcome(true, channel, detail);
        }

        public static Outcome skipped(String channel, String reason) {
            return new Outcome(false, channel, "skipped: " + reason);
        }

        public static Outcome failed(String channel, String reason) {
            return new Outcome(false, channel, "failed: " + reason);
        }
    }

    private final String channelName;

    protected NotificationChannel(String channelName) {
        this.channelName = channelName;
    }

    public final String channelName() {
        return channelName;
    }

    /** Template method: fixed sequence, varying steps delegated to subclasses. */
    public final Outcome send(Notification notification) {
        if (notification == null) {
            return Outcome.skipped(channelName, "no notification supplied");
        }
        if (!supports(notification)) {
            return Outcome.skipped(channelName, "channel does not handle " + notification.kind());
        }
        Optional<String> address = resolveAddress(notification);
        if (address.isEmpty()) {
            return Outcome.skipped(channelName, "no address available for this recipient");
        }
        try {
            String payload = render(notification);
            transmit(address.get(), payload, notification);
            return Outcome.delivered(channelName, "sent to " + maskAddress(address.get()));
        } catch (RuntimeException e) {
            // Delivery is best effort: report, never propagate into the caller's transaction.
            return Outcome.failed(channelName, e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    /** Whether this channel handles the notification at all. */
    protected abstract boolean supports(Notification notification);

    /** Channel-specific address, empty when the recipient cannot be reached this way. */
    protected abstract Optional<String> resolveAddress(Notification notification);

    /** Channel-specific rendering of the message body. */
    protected abstract String render(Notification notification);

    /** Actual transport. May throw; {@link #send} converts failures into an outcome. */
    protected abstract void transmit(String address, String payload, Notification notification);

    /** Addresses appear in delivery outcomes, so they are masked before they can reach a log. */
    protected String maskAddress(String address) {
        if (address.length() <= 4) {
            return "*".repeat(address.length());
        }
        return address.charAt(0) + "*".repeat(address.length() - 3) + address.substring(address.length() - 2);
    }
}
