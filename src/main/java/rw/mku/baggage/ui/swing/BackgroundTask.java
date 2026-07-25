package rw.mku.baggage.ui.swing;

import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Runs service calls off the event dispatch thread and delivers the result back onto it.
 *
 * <p>Every database query, TCP call and report in this client goes through here. That is the
 * single rule that keeps the interface responsive: the EDT is the only thread allowed to touch a
 * Swing component, and it is also the thread that repaints, so a JDBC call made directly from a
 * button handler freezes the window for the duration of the query — the exact failure the brief
 * calls out.</p>
 *
 * <p>{@link SwingWorker#doInBackground()} runs on a worker thread and {@link SwingWorker#done()}
 * runs on the EDT, so the callbacks below are safe to update components from without any further
 * ceremony.</p>
 *
 * <p>Failures are unwrapped before they reach the caller. A {@link SwingWorker} wraps whatever
 * the background work threw in an {@link ExecutionException}, and a UI that reported <em>that</em>
 * would show the user "ExecutionException" instead of "Bag tag must be 10 digits".</p>
 *
 * @param <T> result type produced in the background
 */
public final class BackgroundTask<T> {

    private static final Logger LOG = Logger.getLogger(BackgroundTask.class.getName());

    private final Supplier<T> work;
    private Consumer<T> onSuccess = result -> { };
    private Consumer<Throwable> onFailure = error ->
            LOG.log(Level.WARNING, "Background task failed", error);
    private Runnable onFinally = () -> { };

    private BackgroundTask(Supplier<T> work) {
        this.work = work;
    }

    /** Describes work to run in the background. Nothing starts until {@link #execute()}. */
    public static <T> BackgroundTask<T> of(Supplier<T> work) {
        return new BackgroundTask<>(work);
    }

    /** Runs on the event dispatch thread with the result. */
    public BackgroundTask<T> onSuccess(Consumer<T> handler) {
        this.onSuccess = handler;
        return this;
    }

    /** Runs on the event dispatch thread with the unwrapped cause. */
    public BackgroundTask<T> onFailure(Consumer<Throwable> handler) {
        this.onFailure = handler;
        return this;
    }

    /** Runs on the event dispatch thread after either outcome — use it to clear a busy state. */
    public BackgroundTask<T> onFinally(Runnable handler) {
        this.onFinally = handler;
        return this;
    }

    public void execute() {
        new SwingWorker<T, Void>() {
            @Override
            protected T doInBackground() {
                return work.get();
            }

            @Override
            protected void done() {
                try {
                    onSuccess.accept(get());
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    onFailure.accept(e);
                } catch (ExecutionException e) {
                    onFailure.accept(e.getCause() == null ? e : e.getCause());
                } catch (RuntimeException e) {
                    onFailure.accept(e);
                } finally {
                    onFinally.run();
                }
            }
        }.execute();
    }

    /**
     * Development guard: fails loudly when a method that must run on the EDT does not.
     *
     * <p>Swing's threading bugs are intermittent and appear as impossible repaints rather than as
     * exceptions, so it is worth asserting rather than hoping.</p>
     */
    public static void assertEventDispatchThread() {
        assert SwingUtilities.isEventDispatchThread()
                : "This method must be called on the event dispatch thread, but ran on "
                + Thread.currentThread().getName();
    }
}
