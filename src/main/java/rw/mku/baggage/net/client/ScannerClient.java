package rw.mku.baggage.net.client;

import rw.mku.baggage.domain.ScanType;
import rw.mku.baggage.net.protocol.ErrorCode;
import rw.mku.baggage.net.protocol.FrameCodec;
import rw.mku.baggage.net.protocol.Message;
import rw.mku.baggage.net.protocol.MessageType;
import rw.mku.baggage.net.protocol.ProtocolException;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Client for a handheld scanner or courier terminal.
 *
 * <p>Owns the awkward parts of talking to a server over an unreliable link:</p>
 * <ul>
 *   <li><b>Reconnect with capped exponential backoff and jitter.</b> Jitter matters at an
 *       airport: when a wireless access point comes back, every handheld in the hall reconnects
 *       at once, and identical backoff turns that into a synchronised stampede.</li>
 *   <li><b>Re-authentication.</b> A reconnected socket has no session, so stored credentials are
 *       replayed automatically and the operator is not asked to log in again mid-shift.</li>
 *   <li><b>Store and forward.</b> Requests made while offline go to an {@link OfflineQueue} and
 *       are replayed on reconnect, which is safe because each carries an idempotency key.</li>
 * </ul>
 *
 * <p>Not thread-safe by design: one instance drives one socket from one thread. The Swing
 * terminal calls it from a background worker, never from the event dispatch thread.</p>
 */
public final class ScannerClient implements AutoCloseable {

    private static final Logger LOG = Logger.getLogger(ScannerClient.class.getName());

    private static final Duration INITIAL_BACKOFF = Duration.ofMillis(250);
    private static final Duration MAX_BACKOFF = Duration.ofSeconds(15);
    private static final int MAX_SEND_ATTEMPTS = 3;

    private final String host;
    private final int port;
    private final String deviceId;
    private final Duration connectTimeout;
    private final Duration readTimeout;
    private final FrameCodec frameCodec = new FrameCodec();
    private final OfflineQueue offlineQueue;
    private final AtomicLong requestCounter = new AtomicLong();

    private Socket socket;
    private DataInputStream in;
    private OutputStream out;

    private String username;
    private char[] password;
    private String sessionToken;
    private String role;
    private Long userId;
    private Consumer<String> statusListener = status -> { };

    public ScannerClient(String host, int port, String deviceId) {
        this(host, port, deviceId, Duration.ofSeconds(5), Duration.ofSeconds(30),
                new OfflineQueue(500));
    }

    public ScannerClient(String host, int port, String deviceId, Duration connectTimeout,
                         Duration readTimeout, OfflineQueue offlineQueue) {
        this.host = host;
        this.port = port;
        this.deviceId = deviceId.toUpperCase(java.util.Locale.ROOT);
        this.connectTimeout = connectTimeout;
        this.readTimeout = readTimeout;
        this.offlineQueue = offlineQueue;
    }

    /** Receives short status lines for the terminal's status bar. */
    public void onStatus(Consumer<String> listener) {
        this.statusListener = listener == null ? status -> { } : listener;
    }

    // ------------------------------------------------------------------ connection

    /** Opens the socket and completes the HELLO handshake. */
    public Message connect() throws IOException {
        closeSocketQuietly();
        socket = new Socket();
        socket.setTcpNoDelay(true);
        socket.connect(new InetSocketAddress(host, port), (int) connectTimeout.toMillis());
        socket.setSoTimeout((int) readTimeout.toMillis());
        in = FrameCodec.wrap(socket.getInputStream());
        out = socket.getOutputStream();

        Message welcome = exchange(Message.of(MessageType.HELLO, nextRequestId("hello"))
                .header("device", deviceId)
                .header("client", "brp-java-client/1.0")
                .build());

        status("Connected to %s:%d".formatted(host, port));
        LOG.info(() -> "Connected to %s:%d as device %s".formatted(host, port, deviceId));
        return welcome;
    }

    public boolean isConnected() {
        return socket != null && socket.isConnected() && !socket.isClosed();
    }

    public boolean isAuthenticated() {
        return sessionToken != null;
    }

    /**
     * Authenticates and stores the credentials for automatic re-authentication.
     *
     * <p>The password is held for the lifetime of the terminal session because a courier in a van
     * cannot retype it every time the link drops. It is wiped by {@link #close()}.</p>
     */
    public Message authenticate(String user, char[] secret) throws IOException {
        this.username = user;
        this.password = secret.clone();

        Message reply = exchange(Message.of(MessageType.AUTH, nextRequestId("auth"))
                .header("username", user)
                .header("password", new String(secret))
                .build());

        if (reply.type() == MessageType.ERROR) {
            java.util.Arrays.fill(this.password, '\0');
            this.password = null;
            throw new ProtocolException(reply.errorCode(),
                    reply.header("detail").orElse("Authentication failed"));
        }
        this.sessionToken = reply.requireHeader("token");
        this.role = reply.headerOrDefault("role", "UNKNOWN");
        this.userId = reply.optionalLong("user-id").orElse(null);
        status("Signed in as %s (%s)".formatted(user, role));
        return reply;
    }

    public Optional<String> role() {
        return Optional.ofNullable(role);
    }

    public Optional<Long> userId() {
        return Optional.ofNullable(userId);
    }

    // ------------------------------------------------------------------ operations

    /** Submits a tag read. Queued offline when the server is unreachable. */
    public Message scan(String bagTag, ScanType scanType, String location, Instant occurredAt) {
        return submit(Message.of(MessageType.SCAN, nextRequestId("scan"))
                .header("tag", bagTag)
                .header("scan-type", scanType.name())
                .header("location", location)
                .header("occurred-at", (occurredAt == null ? Instant.now() : occurredAt).toString())
                .build());
    }

    /**
     * Accepts custody of a bag for the signed-in user.
     *
     * @param expectedHolder user id the client believes holds the bag, or null for an unheld bag.
     *                       The server refuses the transfer if that belief is already stale.
     */
    public Message transferCustody(String caseReference, String location,
                                   String acknowledgement, String note, Long expectedHolder) {
        return submit(Message.of(MessageType.TRANSFER, nextRequestId("xfer"))
                .header("case", caseReference)
                .header("location", location)
                .header("acknowledgement", acknowledgement)
                .header("note", note)
                .header("expected-from", expectedHolder == null ? "none" : expectedHolder.toString())
                .header("occurred-at", Instant.now().toString())
                .build());
    }

    /** Courier confirmation of handover at the delivery address. */
    public Message completeDelivery(long deliveryId, String document, String tagStub) {
        return submit(Message.of(MessageType.DELIVER, nextRequestId("dlv"))
                .header("delivery-id", deliveryId)
                .header("document", document)
                .header("tag-stub", tagStub)
                .build());
    }

    public Message ping() {
        return submit(Message.of(MessageType.PING, nextRequestId("ping")).build());
    }

    /**
     * Sends a request, reconnecting and retrying on transport failure.
     *
     * <p>When every attempt fails the request is queued rather than lost, and the caller is told
     * so through a synthetic {@code ERROR} reply carrying {@link ErrorCode#TIMEOUT}, which is
     * marked retryable.</p>
     */
    public Message submit(Message request) {
        IOException lastFailure = null;

        for (int attempt = 1; attempt <= MAX_SEND_ATTEMPTS; attempt++) {
            try {
                if (!isConnected()) {
                    reconnectAndReauthenticate(attempt);
                }
                Message reply = exchange(request);

                if (reply.type() == MessageType.ERROR
                        && reply.errorCode() == ErrorCode.SESSION_EXPIRED && password != null) {
                    // Expected on a long shift: sign in again and retry once, transparently.
                    LOG.fine("Session expired; re-authenticating");
                    authenticate(username, password);
                    reply = exchange(request);
                }
                flushOfflineQueue();
                return reply;

            } catch (IOException e) {
                lastFailure = e;
                int failedAttempt = attempt;
                LOG.log(Level.FINE, e,
                        () -> "Attempt " + failedAttempt + " failed for " + request.type());
                closeSocketQuietly();
                if (attempt < MAX_SEND_ATTEMPTS) {
                    sleepBackoff(attempt);
                }
            }
        }

        boolean queued = offlineQueue.enqueue(request);
        String detail = queued
                ? "Server unreachable; request queued for retry (%d pending)".formatted(offlineQueue.size())
                : "Server unreachable and the offline queue is full; request NOT stored";
        status(detail);
        LOG.log(Level.WARNING, lastFailure, () -> detail);
        return Message.error(queued ? ErrorCode.TIMEOUT : ErrorCode.INTERNAL_ERROR,
                detail, request.requestId());
    }

    /** Replays queued requests after connectivity returns. */
    public int flushOfflineQueue() {
        int sent = 0;
        while (isConnected() && !offlineQueue.isEmpty()) {
            Optional<Message> next = offlineQueue.poll();
            if (next.isEmpty()) {
                break;
            }
            Message queued = next.get();
            try {
                Message reply = exchange(queued);
                sent++;
                LOG.fine(() -> "Replayed queued %s: %s".formatted(queued.type(), reply.type()));
            } catch (IOException e) {
                // Put it back so nothing is lost, and stop until the link is healthy again.
                offlineQueue.requeueFront(queued);
                closeSocketQuietly();
                break;
            }
        }
        if (sent > 0) {
            int flushed = sent;
            status("Replayed %d queued request(s)".formatted(flushed));
        }
        return sent;
    }

    public OfflineQueue offlineQueue() {
        return offlineQueue;
    }

    // ------------------------------------------------------------------ transport

    /** Writes a request and reads exactly one reply. */
    private Message exchange(Message request) throws IOException {
        if (!isConnected()) {
            throw new IOException("Not connected");
        }
        frameCodec.write(out, request);
        return frameCodec.read(in);
    }

    private void reconnectAndReauthenticate(int attempt) throws IOException {
        status("Reconnecting (attempt %d)…".formatted(attempt));
        connect();
        if (username != null && password != null) {
            authenticate(username, password);
        }
    }

    /** Capped exponential backoff with full jitter. */
    private void sleepBackoff(int attempt) {
        long baseMillis = Math.min(
                MAX_BACKOFF.toMillis(),
                INITIAL_BACKOFF.toMillis() * (1L << Math.min(attempt - 1, 20)));
        long sleepMillis = ThreadLocalRandom.current().nextLong(baseMillis / 2 + 1, baseMillis + 1);
        try {
            Thread.sleep(sleepMillis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private String nextRequestId(String prefix) {
        return "%s-%s-%d-%d".formatted(prefix, deviceId.toLowerCase(java.util.Locale.ROOT),
                System.currentTimeMillis(), requestCounter.incrementAndGet());
    }

    private void status(String message) {
        statusListener.accept(message);
    }

    private void closeSocketQuietly() {
        if (socket != null) {
            try {
                socket.close();
            } catch (IOException e) {
                LOG.log(Level.FINEST, "Socket close failed", e);
            }
        }
        socket = null;
        in = null;
        out = null;
    }

    /** Sends BYE if possible, then releases the socket and wipes the stored password. */
    @Override
    public void close() {
        if (isConnected()) {
            try {
                exchange(Message.of(MessageType.BYE, nextRequestId("bye")).build());
            } catch (IOException | ProtocolException e) {
                LOG.log(Level.FINE, "BYE could not be sent", e);
            }
        }
        closeSocketQuietly();
        if (password != null) {
            java.util.Arrays.fill(password, '\0');
            password = null;
        }
        sessionToken = null;
        status("Disconnected");
    }

    public String deviceId() {
        return deviceId;
    }

    public String host() {
        return host;
    }

    public int port() {
        return port;
    }
}
