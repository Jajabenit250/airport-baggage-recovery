package rw.mku.baggage.net.server;

import rw.mku.baggage.infrastructure.logging.CorrelationId;
import rw.mku.baggage.net.protocol.ErrorCode;
import rw.mku.baggage.net.protocol.FrameCodec;
import rw.mku.baggage.net.protocol.Message;
import rw.mku.baggage.net.protocol.MessageType;
import rw.mku.baggage.net.protocol.ProtocolCodec;
import rw.mku.baggage.net.protocol.ProtocolException;

import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.OutputStream;
import java.net.Socket;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Serves one scanner or courier connection, start to finish, on its own virtual thread.
 *
 * <p>Written as a plain blocking read-dispatch-write loop. With virtual threads that is the
 * simple option <em>and</em> the scalable one: thousands of mostly-idle handhelds cost stack
 * space rather than platform threads, and the code reads like the protocol it implements instead
 * of like a callback graph.</p>
 *
 * <p>Every exit path closes the socket. The {@code finally} block is the only place that closes
 * it, so there is exactly one shutdown route regardless of whether the connection ended in a
 * clean BYE, a timeout, a framing violation or a server shutdown.</p>
 */
public final class ClientConnection implements Runnable {

    private static final Logger LOG = Logger.getLogger(ClientConnection.class.getName());

    private final Socket socket;
    private final FrameCodec frameCodec;
    private final RequestDispatcher dispatcher;
    private final IdempotencyCache idempotencyCache;
    private final ConnectionRegistry registry;
    private final ConnectionState state;
    private final Duration idleTimeout;

    public ClientConnection(Socket socket,
                            FrameCodec frameCodec,
                            RequestDispatcher dispatcher,
                            IdempotencyCache idempotencyCache,
                            ConnectionRegistry registry,
                            String connectionId,
                            Duration readTimeout,
                            Duration idleTimeout) {
        this.socket = socket;
        this.frameCodec = frameCodec;
        this.dispatcher = dispatcher;
        this.idempotencyCache = idempotencyCache;
        this.registry = registry;
        this.idleTimeout = idleTimeout;
        this.state = new ConnectionState(connectionId,
                socket.getRemoteSocketAddress() == null
                        ? "unknown" : socket.getRemoteSocketAddress().toString(),
                Instant.now());
        try {
            // A blocked read must not pin a thread for ever if the peer vanishes without a FIN.
            socket.setSoTimeout((int) readTimeout.toMillis());
            socket.setTcpNoDelay(true);
        } catch (SocketException e) {
            LOG.log(Level.WARNING, "Could not configure socket options", e);
        }
    }

    public ConnectionState state() {
        return state;
    }

    @Override
    public void run() {
        registry.register(state);
        LOG.fine(() -> "Connection opened: " + state.describe());

        try (Socket managed = socket;
             DataInputStream in = FrameCodec.wrap(managed.getInputStream());
             OutputStream out = managed.getOutputStream()) {

            serve(in, out);

        } catch (IOException e) {
            LOG.log(Level.FINE, e, () -> "I/O ended connection " + state.connectionId());
        } finally {
            registry.unregister(state);
            LOG.fine(() -> "Connection closed: %s after %d requests, %d errors"
                    .formatted(state.describe(), state.requestsHandled(), state.errorsReturned()));
        }
    }

    private void serve(DataInputStream in, OutputStream out) throws IOException {
        while (!Thread.currentThread().isInterrupted() && !socket.isClosed()) {
            Message request;
            try {
                request = frameCodec.read(in);
            } catch (EOFException e) {
                LOG.fine(() -> "Peer closed " + state.connectionId());
                return;
            } catch (SocketTimeoutException e) {
                if (isIdleTooLong()) {
                    sendQuietly(out, Message.error(ErrorCode.TIMEOUT,
                            "Closing idle connection", Message.NO_REQUEST_ID));
                    return;
                }
                continue; // Read timed out but the connection is still within its idle budget.
            } catch (ProtocolException e) {
                // Framing is no longer trustworthy: report and close rather than resynchronise.
                state.recordError();
                LOG.info(() -> "Framing violation on %s: %s".formatted(state.describe(), e.getMessage()));
                sendQuietly(out, Message.error(e.errorCode(), e.getMessage(),
                        e.requestId().orElse(Message.NO_REQUEST_ID)));
                return;
            }

            boolean keepGoing = handle(request, out);
            if (!keepGoing) {
                return;
            }
        }
    }

    /** Handles one request. Returns false when the connection should close afterwards. */
    private boolean handle(Message request, OutputStream out) throws IOException {
        Instant now = Instant.now();
        state.touch(now);

        // One correlation id per request, threaded through services, audit rows and log lines.
        String correlationId = request.hasRequestId()
                ? request.requestId() : CorrelationId.generate();

        Message reply = CorrelationId.call(correlationId, () -> {
            Optional<String> cached = request.type().isMutating() && request.hasRequestId()
                    ? idempotencyCache.lookup(request.requestId(), now)
                    : Optional.empty();

            if (cached.isPresent()) {
                LOG.fine(() -> "Replaying cached reply for " + request.requestId());
                return ProtocolCodec.decode(cached.get());
            }

            Message response = dispatcher.dispatch(request, state);

            // Only successful mutations are cached. Caching an error would make a transient
            // failure permanent for that request id, and the client could never retry it.
            if (request.type().isMutating() && request.hasRequestId()
                    && response.type() == MessageType.ACK) {
                idempotencyCache.remember(request.requestId(), ProtocolCodec.encode(response), now);
            }
            return response;
        });

        frameCodec.write(out, reply);

        if (reply.type() == MessageType.GOODBYE) {
            return false;
        }
        return !(reply.type() == MessageType.ERROR && reply.errorCode().fatalToConnection());
    }

    private boolean isIdleTooLong() {
        return Duration.between(state.lastActivity(), Instant.now()).compareTo(idleTimeout) > 0;
    }

    /** Best-effort final write; a peer that has already gone is not an error worth raising. */
    private void sendQuietly(OutputStream out, Message message) {
        try {
            frameCodec.write(out, message);
        } catch (IOException | ProtocolException e) {
            LOG.log(Level.FINE, e, () -> "Could not send final frame on " + state.connectionId());
        }
    }

    /** Closes the socket from outside, used by server shutdown to unblock a waiting read. */
    public void closeQuietly() {
        try {
            socket.close();
        } catch (IOException e) {
            LOG.log(Level.FINE, "Socket close failed", e);
        }
    }
}
