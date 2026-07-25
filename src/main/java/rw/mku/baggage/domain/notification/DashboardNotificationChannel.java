package rw.mku.baggage.domain.notification;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Optional;

/**
 * Staff channel: keeps a bounded, newest-first ring of alerts for the supervisor dashboard.
 *
 * <p>Bounded on purpose. An unbounded alert list is a slow memory leak in a server that runs for
 * weeks, and nobody scrolls past the newest few dozen anyway. Reads and writes are synchronised
 * because TCP handler threads write while servlet request threads read.</p>
 */
public final class DashboardNotificationChannel extends NotificationChannel {

    private final int capacity;
    private final Deque<Notification> alerts = new ArrayDeque<>();

    public DashboardNotificationChannel() {
        this(100);
    }

    public DashboardNotificationChannel(int capacity) {
        super("dashboard");
        if (capacity < 1) {
            throw new IllegalArgumentException("capacity must be positive");
        }
        this.capacity = capacity;
    }

    @Override
    protected boolean supports(Notification notification) {
        // Staff alerts always, passenger notifications only when they signal a problem.
        return notification.isForStaff() || notification.severity() != Notification.Severity.INFO;
    }

    @Override
    protected Optional<String> resolveAddress(Notification notification) {
        return Optional.of("operations-dashboard");
    }

    @Override
    protected String render(Notification notification) {
        return "[%s] %s — %s".formatted(
                notification.severity(), notification.subject(), notification.caseRef());
    }

    @Override
    protected void transmit(String address, String payload, Notification notification) {
        synchronized (alerts) {
            alerts.addFirst(notification);
            while (alerts.size() > capacity) {
                alerts.removeLast();
            }
        }
    }

    /** Newest-first snapshot for the dashboard view. */
    public List<Notification> recent(int limit) {
        synchronized (alerts) {
            return alerts.stream().limit(Math.max(0, limit)).toList();
        }
    }

    public int size() {
        synchronized (alerts) {
            return alerts.size();
        }
    }

    public void clear() {
        synchronized (alerts) {
            alerts.clear();
        }
    }

    @Override
    protected String maskAddress(String address) {
        return address; // Not a personal address; nothing to redact.
    }
}
