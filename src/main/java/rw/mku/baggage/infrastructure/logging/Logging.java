package rw.mku.baggage.infrastructure.logging;

import rw.mku.baggage.infrastructure.config.AppConfig;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.logging.ConsoleHandler;
import java.util.logging.FileHandler;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogManager;
import java.util.logging.Logger;

/**
 * Configures {@code java.util.logging} once, from configuration rather than from code.
 *
 * <p>{@code logging.level} and {@code logging.file} are ordinary settings, so a demonstration
 * can be run at {@code FINE} without recompiling anything. The file handler rotates
 * ({@code 5 × 2 MB} by default) because an unbounded log on a machine that runs the TCP server
 * for a week is an outage waiting to happen.</p>
 *
 * <p>JDK platform loggers ({@code System.Logger}) route here as well, so the whole process emits
 * one consistent, correlation-tagged format.</p>
 */
public final class Logging {

    private static volatile boolean configured;

    private Logging() {
    }

    /** Idempotent: safe to call from every launcher, only the first call takes effect. */
    public static synchronized void configure(AppConfig config) {
        if (configured) {
            return;
        }
        Level level = parseLevel(config.get("logging.level", "INFO"));
        boolean console = config.getBoolean("logging.console", true);
        Path file = config.getPath("logging.file", "logs/baggage.log");
        int rotateCount = config.getInt("logging.rotate.count", 5, 1, 50);
        int rotateBytes = config.getInt("logging.rotate.bytes", 2 * 1024 * 1024, 64 * 1024, 64 * 1024 * 1024);

        LogManager.getLogManager().reset();
        Logger root = Logger.getLogger("");
        root.setLevel(level);

        if (console) {
            ConsoleHandler handler = new ConsoleHandler();
            handler.setFormatter(new StructuredFormatter());
            handler.setLevel(level);
            root.addHandler(handler);
        }

        try {
            Path parent = file.toAbsolutePath().getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            FileHandler handler = new FileHandler(file.toString(), rotateBytes, rotateCount, true);
            handler.setFormatter(new StructuredFormatter());
            handler.setLevel(level);
            root.addHandler(handler);
        } catch (IOException e) {
            // A missing log file must not stop the airport working; warn on the console instead.
            root.log(Level.WARNING, "File logging disabled, could not open " + file, new UncheckedIOException(e));
        }

        // Third-party chatter we do not want in an operations log.
        Logger.getLogger("org.apache").setLevel(Level.WARNING);
        Logger.getLogger("sun.rmi").setLevel(Level.WARNING);

        configured = true;
        Logger.getLogger(Logging.class.getName()).log(Level.INFO,
                "Logging configured level={0} file={1} console={2}",
                new Object[] { level, file, console });
    }

    /** Test hook: allows a later {@link #configure} call to take effect again. */
    static synchronized void resetForTesting() {
        configured = false;
    }

    public static Logger logger(Class<?> owner) {
        return Logger.getLogger(owner.getName());
    }

    private static Level parseLevel(String raw) {
        try {
            return Level.parse(raw.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return Level.INFO;
        }
    }
}
