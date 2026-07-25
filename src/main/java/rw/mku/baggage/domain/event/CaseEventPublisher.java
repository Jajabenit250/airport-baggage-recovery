package rw.mku.baggage.domain.event;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;

/**
 * Observer registry for {@link CaseEvent}s.
 *
 * <p>Backed by a {@link CopyOnWriteArrayList}: subscriptions change rarely (at start-up, and
 * whenever a Swing window opens) while publication happens on every custody action from many
 * threads at once, which is exactly the read-dominated pattern that structure is for. Publishing
 * therefore takes no lock and cannot deadlock against a listener that subscribes from inside a
 * callback.</p>
 *
 * <p>Each listener is isolated: one that throws is reported through the failure handler and the
 * remaining listeners still receive the event. A failing dashboard widget must not stop the
 * passenger notification behind it.</p>
 */
public final class CaseEventPublisher {

    private final List<CaseEventListener> listeners = new CopyOnWriteArrayList<>();
    private final BiConsumer<CaseEventListener, RuntimeException> failureHandler;

    public CaseEventPublisher() {
        this((listener, error) -> System.getLogger("baggage.events")
                .log(System.Logger.Level.WARNING,
                        "Listener " + listener.listenerName() + " failed: " + error));
    }

    public CaseEventPublisher(BiConsumer<CaseEventListener, RuntimeException> failureHandler) {
        this.failureHandler = failureHandler;
    }

    /**
     * Registers a listener and returns a handle that removes it again.
     *
     * <p>Returning a subscription rather than exposing {@code unsubscribe(listener)} means a
     * Swing window can dispose of exactly its own registration, including when the listener was
     * a lambda it no longer holds a reference to.</p>
     */
    public Subscription subscribe(CaseEventListener listener) {
        if (listener == null) {
            throw new IllegalArgumentException("listener is required");
        }
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    public void publish(CaseEvent event) {
        if (event == null) {
            return;
        }
        for (CaseEventListener listener : listeners) {
            try {
                listener.onEvent(event);
            } catch (RuntimeException e) {
                failureHandler.accept(listener, e);
            }
        }
    }

    public int listenerCount() {
        return listeners.size();
    }

    /** Handle that detaches one listener. Closeable so it fits try-with-resources in tests. */
    @FunctionalInterface
    public interface Subscription extends AutoCloseable {
        @Override
        void close();
    }
}
