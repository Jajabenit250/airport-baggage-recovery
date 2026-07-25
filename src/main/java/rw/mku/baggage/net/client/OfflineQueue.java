package rw.mku.baggage.net.client;

import rw.mku.baggage.net.protocol.Message;
import rw.mku.baggage.net.protocol.ProtocolCodec;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayDeque;
import java.util.Base64;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Bounded store-and-forward queue for requests made while the server is unreachable.
 *
 * <p>A handheld on an apron loses signal constantly. Failing a scan outright would mean the
 * operator either re-scans later from memory or the read is simply lost, so unsent requests are
 * queued and replayed on reconnect. Replay is safe precisely because every mutating request
 * carries an idempotency key: if the original did reach the server before the link dropped, the
 * replay is recognised and answered from the original result.</p>
 *
 * <p>Optionally journalled to disk. A scanner that is power-cycled — or whose battery dies mid
 * shift, which is the common case — otherwise loses everything it had buffered. The journal is
 * one Base64 line per message, appended on enqueue and rewritten on drain, so a partially
 * written line at the tail can be discarded without losing the rest.</p>
 *
 * <p>The queue is bounded and <em>refuses</em> when full rather than discarding. Silently
 * dropping the oldest scan would delete evidence the operator believes was captured; a visible
 * refusal tells them to stop and restore connectivity.</p>
 */
public final class OfflineQueue {

    private static final Logger LOG = Logger.getLogger(OfflineQueue.class.getName());

    private final int capacity;
    private final Path journal;
    private final Deque<Message> pending = new ArrayDeque<>();

    public OfflineQueue(int capacity) {
        this(capacity, null);
    }

    public OfflineQueue(int capacity, Path journal) {
        if (capacity < 1) {
            throw new IllegalArgumentException("capacity must be positive");
        }
        this.capacity = capacity;
        this.journal = journal;
        if (journal != null) {
            restore();
        }
    }

    /**
     * Adds a request to the queue.
     *
     * @return false when the queue is full, in which case the caller must surface the failure
     */
    public synchronized boolean enqueue(Message message) {
        if (pending.size() >= capacity) {
            LOG.warning(() -> "Offline queue is full at %d messages; refusing %s"
                    .formatted(capacity, message.type()));
            return false;
        }
        pending.addLast(message);
        appendToJournal(message);
        LOG.fine(() -> "Queued %s offline (%d pending)".formatted(message.type(), pending.size()));
        return true;
    }

    /** Removes and returns the oldest queued request. */
    public synchronized Optional<Message> poll() {
        Message head = pending.pollFirst();
        if (head != null) {
            rewriteJournal();
        }
        return Optional.ofNullable(head);
    }

    /** Returns the oldest queued request to the front after a failed send. */
    public synchronized void requeueFront(Message message) {
        pending.addFirst(message);
        rewriteJournal();
    }

    /** Snapshot for the client's status panel. */
    public synchronized List<Message> snapshot() {
        return List.copyOf(pending);
    }

    public synchronized int size() {
        return pending.size();
    }

    public synchronized boolean isEmpty() {
        return pending.isEmpty();
    }

    public synchronized void clear() {
        pending.clear();
        rewriteJournal();
    }

    public int capacity() {
        return capacity;
    }

    public Optional<Path> journalFile() {
        return Optional.ofNullable(journal);
    }

    // ------------------------------------------------------------------ journal

    private void appendToJournal(Message message) {
        if (journal == null) {
            return;
        }
        try {
            ensureParent();
            Files.writeString(journal, encode(message) + System.lineSeparator(),
                    StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            // The in-memory queue still holds the message; losing durability is not losing the scan.
            LOG.log(Level.WARNING, "Could not append to the offline journal", e);
        }
    }

    private void rewriteJournal() {
        if (journal == null) {
            return;
        }
        try {
            ensureParent();
            StringBuilder sb = new StringBuilder();
            for (Message message : pending) {
                sb.append(encode(message)).append(System.lineSeparator());
            }
            Files.writeString(journal, sb.toString(), StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
        } catch (IOException e) {
            LOG.log(Level.WARNING, "Could not rewrite the offline journal", e);
        }
    }

    private void restore() {
        if (!Files.isRegularFile(journal)) {
            return;
        }
        try {
            List<String> lines = Files.readAllLines(journal, StandardCharsets.UTF_8);
            int recovered = 0;
            int discarded = 0;
            for (String line : lines) {
                if (line.isBlank()) {
                    continue;
                }
                try {
                    pending.addLast(decode(line));
                    recovered++;
                } catch (RuntimeException e) {
                    // A truncated final line after a power loss: drop that one, keep the rest.
                    discarded++;
                }
                if (pending.size() >= capacity) {
                    break;
                }
            }
            int finalRecovered = recovered;
            int finalDiscarded = discarded;
            LOG.info(() -> "Recovered %d queued messages from the offline journal (%d unreadable)"
                    .formatted(finalRecovered, finalDiscarded));
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read the offline journal " + journal, e);
        }
    }

    private void ensureParent() throws IOException {
        Path parent = journal.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
    }

    /** Base64 so a multi-line payload survives as exactly one journal line. */
    private static String encode(Message message) {
        return Base64.getEncoder().encodeToString(
                ProtocolCodec.encode(message).getBytes(StandardCharsets.UTF_8));
    }

    private static Message decode(String line) {
        return ProtocolCodec.decode(new String(
                Base64.getDecoder().decode(line.trim()), StandardCharsets.UTF_8));
    }
}
