package rw.mku.baggage.infrastructure.logging;

import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;

/**
 * Per-request identifier that ties a TCP frame, the service call it triggered, the SQL
 * transaction, the audit row and every log line together.
 *
 * <p>Held in a {@link ThreadLocal}. The TCP server runs one virtual thread per connection and
 * each request is handled start-to-finish on that thread, so thread-confinement is the right
 * scope; the value is always cleared in a {@code finally} block, which matters because platform
 * threads in the servlet pool are reused across requests and a leaked value would mislabel the
 * next one.</p>
 *
 * <p>The class is a namespace of static methods over a private field — deliberately not a public
 * mutable static that callers could assign.</p>
 */
public final class CorrelationId {

    private static final ThreadLocal<String> CURRENT = new ThreadLocal<>();
    private static final char[] ALPHABET = "0123456789abcdefghijklmnopqrstuvwxyz".toCharArray();

    private CorrelationId() {
    }

    /** Generates a new short, url-safe, non-guessable id. */
    public static String generate() {
        var random = ThreadLocalRandom.current();
        StringBuilder sb = new StringBuilder(12);
        for (int i = 0; i < 12; i++) {
            sb.append(ALPHABET[random.nextInt(ALPHABET.length)]);
        }
        return sb.toString();
    }

    /** The id bound to this thread, if any. */
    public static Optional<String> current() {
        return Optional.ofNullable(CURRENT.get());
    }

    /** The bound id, or {@code "-"} so log formatting never has to null-check. */
    public static String currentOrDash() {
        String value = CURRENT.get();
        return value == null ? "-" : value;
    }

    /** Runs work with the given id bound, restoring the previous value afterwards. */
    public static void run(String correlationId, Runnable work) {
        String previous = CURRENT.get();
        CURRENT.set(correlationId);
        try {
            work.run();
        } finally {
            restore(previous);
        }
    }

    /** Supplier form of {@link #run(String, Runnable)}. */
    public static <T> T call(String correlationId, Supplier<T> work) {
        String previous = CURRENT.get();
        CURRENT.set(correlationId);
        try {
            return work.get();
        } finally {
            restore(previous);
        }
    }

    /** Binds a freshly generated id for the duration of the work. */
    public static <T> T callWithNew(Supplier<T> work) {
        return call(generate(), work);
    }

    private static void restore(String previous) {
        if (previous == null) {
            CURRENT.remove();
        } else {
            CURRENT.set(previous);
        }
    }
}
