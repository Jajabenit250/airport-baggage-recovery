package rw.mku.baggage.domain.event;

/**
 * Observer of case events.
 *
 * <p>Implementations must be quick and must not throw — the publisher isolates failures, but a
 * listener that blocks holds up the thread that committed the transaction. Anything slow should
 * hand off to its own executor.</p>
 */
@FunctionalInterface
public interface CaseEventListener {

    void onEvent(CaseEvent event);

    /** Name used when reporting a listener failure, so a noisy subscriber can be identified. */
    default String listenerName() {
        return getClass().getSimpleName();
    }
}
