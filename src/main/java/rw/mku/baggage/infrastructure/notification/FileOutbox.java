package rw.mku.baggage.infrastructure.notification;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.function.BiConsumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Stand-in transport that appends outgoing messages to a file.
 *
 * <p>The system must demonstrate that passengers are notified without depending on a live SMTP or
 * SMS gateway, so the channel's transport is injected and this implementation writes an outbox
 * the marker can read. Swapping in a real gateway is a constructor argument at the composition
 * root; no channel or service changes.</p>
 *
 * <p>Recipient addresses are masked before they are written. The outbox is a file on disk in a
 * demonstration environment, and passenger contact details do not belong in one.</p>
 */
public final class FileOutbox implements BiConsumer<String, String> {

    private static final Logger LOG = Logger.getLogger(FileOutbox.class.getName());

    private final Path file;
    private final String label;
    private final Object writeLock = new Object();

    public FileOutbox(Path file, String label) {
        this.file = file;
        this.label = label;
    }

    @Override
    public void accept(String address, String payload) {
        String entry = """
                --- %s via %s at %s ---
                to: %s
                %s
                """.formatted(label, "file-outbox", Instant.now(), mask(address), payload);
        // Synchronised because TCP handler threads and Swing workers can both notify at once.
        synchronized (writeLock) {
            try {
                Path parent = file.toAbsolutePath().getParent();
                if (parent != null) {
                    Files.createDirectories(parent);
                }
                Files.writeString(file, entry, StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            } catch (IOException e) {
                // Notification delivery is best effort; a full disk must not fail a custody action.
                LOG.log(Level.WARNING, "Could not append to outbox " + file, e);
            }
        }
    }

    private static String mask(String address) {
        if (address == null || address.length() <= 4) {
            return "****";
        }
        int at = address.indexOf('@');
        if (at > 1) {
            return address.charAt(0) + "***" + address.substring(at);
        }
        return "***" + address.substring(address.length() - 3);
    }

    public Path file() {
        return file;
    }
}
