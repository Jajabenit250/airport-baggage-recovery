package rw.mku.baggage.net.server;

import rw.mku.baggage.application.ApplicationContext;
import rw.mku.baggage.infrastructure.config.AppConfig;
import rw.mku.baggage.net.protocol.FrameCodec;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * TCP server for scanner and courier terminals.
 *
 * <h2>Concurrency model</h2>
 * <p>One virtual thread per connection ({@code Executors.newVirtualThreadPerTaskExecutor}).
 * Scanner connections are long-lived and almost always blocked on a read, which is the worst
 * possible fit for a fixed platform-thread pool — a hundred idle handhelds would consume a
 * hundred OS threads, and a bounded pool would simply refuse the hundred-and-first. Virtual
 * threads make a blocked read nearly free, so the straightforward blocking loop in
 * {@link ClientConnection} scales without becoming asynchronous spaghetti.</p>
 *
 * <p>Unbounded threads are still not unbounded resources: a {@link Semaphore} caps concurrent
 * connections, and a client arriving beyond the cap is refused immediately rather than accepted
 * and starved.</p>
 *
 * <h2>Shutdown</h2>
 * <p>{@link #stop()} closes the listening socket first so no new work arrives, then closes each
 * live connection to unblock its read, then waits for the handlers to finish. Nothing is
 * force-killed while it might hold a transaction open.</p>
 */
public final class ScannerServer implements AutoCloseable {

    private static final Logger LOG = Logger.getLogger(ScannerServer.class.getName());

    private final ApplicationContext context;
    private final String host;
    private final int configuredPort;
    private final int maxConnections;
    private final Duration readTimeout;
    private final Duration idleTimeout;
    private final FrameCodec frameCodec;
    private final RequestDispatcher dispatcher;
    private final IdempotencyCache idempotencyCache;
    private final ConnectionRegistry registry = new ConnectionRegistry();

    private final AtomicBoolean running = new AtomicBoolean();
    private final AtomicLong connectionCounter = new AtomicLong();
    private final List<ClientConnection> live = java.util.Collections.synchronizedList(new java.util.ArrayList<>());

    private ServerSocket serverSocket;
    private ExecutorService connectionExecutor;
    private Thread acceptThread;
    private volatile int boundPort;

    public ScannerServer(ApplicationContext context) {
        AppConfig config = context.config();
        this.context = context;
        this.host = config.get("tcp.host", "127.0.0.1");
        this.configuredPort = config.getInt("tcp.port", 9099, 0, 65535);
        this.maxConnections = config.getInt("tcp.max.connections", 200, 1, 10_000);
        this.readTimeout = config.getDuration("tcp.read.timeout", Duration.ofSeconds(45));
        this.idleTimeout = config.getDuration("tcp.idle.timeout", Duration.ofMinutes(5));
        this.frameCodec = new FrameCodec(config.getInt("tcp.max.frame.bytes",
                FrameCodec.DEFAULT_MAX_FRAME_BYTES, 256, 1024 * 1024));
        this.dispatcher = new RequestDispatcher(context, frameCodec.maxFrameBytes());
        this.idempotencyCache = new IdempotencyCache(
                config.getInt("tcp.idempotency.capacity", 5000, 16, 200_000),
                config.getDuration("tcp.idempotency.window", Duration.ofMinutes(15)));
    }

    /** Binds the socket and starts accepting. Returns once the server is listening. */
    public void start() {
        if (!running.compareAndSet(false, true)) {
            throw new IllegalStateException("Server is already running");
        }
        try {
            serverSocket = new ServerSocket();
            serverSocket.setReuseAddress(true);
            serverSocket.bind(new InetSocketAddress(InetAddress.getByName(host), configuredPort), 128);
            boundPort = serverSocket.getLocalPort();
        } catch (IOException e) {
            running.set(false);
            throw new UncheckedIOException(
                    "Could not bind the scanner server to %s:%d".formatted(host, configuredPort), e);
        }

        connectionExecutor = Executors.newVirtualThreadPerTaskExecutor();
        Semaphore slots = new Semaphore(maxConnections);

        acceptThread = new Thread(() -> acceptLoop(slots), "scanner-accept");
        acceptThread.setDaemon(true);
        acceptThread.start();

        LOG.info(() -> "Scanner server listening on %s:%d (max %d connections, frames up to %d bytes)"
                .formatted(host, boundPort, maxConnections, frameCodec.maxFrameBytes()));
    }

    private void acceptLoop(Semaphore slots) {
        while (running.get()) {
            Socket socket;
            try {
                socket = serverSocket.accept();
            } catch (SocketException e) {
                if (running.get()) {
                    LOG.log(Level.WARNING, "Accept failed", e);
                }
                return; // Socket closed by stop(): the normal shutdown path.
            } catch (IOException e) {
                LOG.log(Level.WARNING, "Accept failed", e);
                continue;
            }

            if (!slots.tryAcquire()) {
                // Refuse rather than queue: a scanner gets a fast failure and retries, instead of
                // waiting on a connection the server has no capacity to serve.
                LOG.warning(() -> "Connection limit %d reached, refusing %s"
                        .formatted(maxConnections, socket.getRemoteSocketAddress()));
                closeQuietly(socket);
                continue;
            }

            String connectionId = "conn-" + connectionCounter.incrementAndGet();
            ClientConnection connection = new ClientConnection(socket, frameCodec, dispatcher,
                    idempotencyCache, registry, connectionId, readTimeout, idleTimeout);
            live.add(connection);

            connectionExecutor.execute(() -> {
                try {
                    connection.run();
                } finally {
                    live.remove(connection);
                    slots.release();
                }
            });
        }
    }

    /**
     * Stops accepting, closes live connections and waits for handlers to finish.
     *
     * <p>Idempotent, so a shutdown hook and an explicit call cannot conflict.</p>
     */
    public void stop() {
        if (!running.compareAndSet(true, false)) {
            return;
        }
        LOG.info("Scanner server stopping");

        closeQuietly(serverSocket);          // 1. no new connections
        List.copyOf(live).forEach(ClientConnection::closeQuietly);  // 2. unblock reads

        if (connectionExecutor != null) {
            connectionExecutor.shutdown();   // 3. let handlers finish their current request
            try {
                if (!connectionExecutor.awaitTermination(10, TimeUnit.SECONDS)) {
                    LOG.warning("Connection handlers did not finish within 10s; forcing shutdown");
                    connectionExecutor.shutdownNow();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                connectionExecutor.shutdownNow();
            }
        }
        if (acceptThread != null) {
            acceptThread.interrupt();
        }
        registry.clear();
        idempotencyCache.clear();
        LOG.info("Scanner server stopped");
    }

    @Override
    public void close() {
        stop();
    }

    // ------------------------------------------------------------------ status

    public boolean isRunning() {
        return running.get();
    }

    /** Actual bound port. Differs from the configured one when port 0 was requested. */
    public int port() {
        return boundPort;
    }

    public String host() {
        return host;
    }

    public ConnectionRegistry connections() {
        return registry;
    }

    public IdempotencyCache idempotencyCache() {
        return idempotencyCache;
    }

    /** One-line status for the dashboard and the launcher banner. */
    public String status() {
        return "listening=%s host=%s port=%d connections=%d authenticated=%d requests=%d cached=%d"
                .formatted(running.get(), host, boundPort, registry.activeCount(),
                        registry.authenticatedCount(), registry.totalRequestsHandled(),
                        idempotencyCache.size());
    }

    /** Housekeeping sweep the launcher runs periodically. */
    public void sweep() {
        int purged = idempotencyCache.purgeExpired(Instant.now());
        if (purged > 0) {
            LOG.fine(() -> "Purged " + purged + " expired idempotency entries");
        }
    }

    public ApplicationContext context() {
        return context;
    }

    private static void closeQuietly(java.io.Closeable closeable) {
        if (closeable == null) {
            return;
        }
        try {
            closeable.close();
        } catch (IOException e) {
            LOG.log(Level.FINE, "Close failed", e);
        }
    }
}
