package rw.mku.baggage.net.server;

import rw.mku.baggage.application.ApplicationContext;
import rw.mku.baggage.application.command.RecordScanCommand;
import rw.mku.baggage.application.command.TransferCustodyCommand;
import rw.mku.baggage.application.dto.ScanResult;
import rw.mku.baggage.application.security.Session;
import rw.mku.baggage.domain.ScanType;
import rw.mku.baggage.domain.exception.AuthenticationException;
import rw.mku.baggage.domain.exception.AuthorizationException;
import rw.mku.baggage.domain.exception.CustodyConflictException;
import rw.mku.baggage.domain.exception.DomainException;
import rw.mku.baggage.domain.exception.EntityNotFoundException;
import rw.mku.baggage.domain.exception.IllegalCaseTransitionException;
import rw.mku.baggage.domain.exception.ReleaseNotPermittedException;
import rw.mku.baggage.domain.exception.ValidationException;
import rw.mku.baggage.domain.model.CustodyTransfer;
import rw.mku.baggage.domain.model.ReleaseRecord;
import rw.mku.baggage.infrastructure.logging.CorrelationId;
import rw.mku.baggage.infrastructure.persistence.DataAccessException;
import rw.mku.baggage.net.protocol.ErrorCode;
import rw.mku.baggage.net.protocol.Message;
import rw.mku.baggage.net.protocol.MessageType;
import rw.mku.baggage.net.protocol.ProtocolException;

import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Routes a parsed request to its handler and turns any failure into a defined protocol error.
 *
 * <p>Three responsibilities that every message shares live here rather than in the handlers:
 * requiring a session for the types that need one, requiring an idempotency key for mutating
 * types, and translating exceptions. Centralising them means a new handler cannot forget any of
 * the three.</p>
 */
public final class RequestDispatcher {

    private static final Logger LOG = Logger.getLogger(RequestDispatcher.class.getName());

    /** Rejects a device clock further than this from the server's. */
    private static final Duration MAX_CLOCK_SKEW = Duration.ofMinutes(5);

    private final ApplicationContext context;
    private final Map<MessageType, RequestHandler> handlers = new EnumMap<>(MessageType.class);
    private final int maxFrameBytes;

    public RequestDispatcher(ApplicationContext context, int maxFrameBytes) {
        this.context = context;
        this.maxFrameBytes = maxFrameBytes;
        registerHandlers();
    }

    private void registerHandlers() {
        handlers.put(MessageType.HELLO, this::handleHello);
        handlers.put(MessageType.AUTH, this::handleAuth);
        handlers.put(MessageType.SCAN, this::handleScan);
        handlers.put(MessageType.TRANSFER, this::handleTransfer);
        handlers.put(MessageType.DELIVER, this::handleDeliver);
        handlers.put(MessageType.PING, this::handlePing);
        handlers.put(MessageType.BYE, this::handleBye);
    }

    /**
     * Dispatches one request and always produces a reply.
     *
     * <p>Never throws: a handler failure becomes an ERROR frame, because a scanner waiting on a
     * reply that never comes is worse than one that receives a refusal.</p>
     */
    public Message dispatch(Message request, ConnectionState state) {
        try {
            if (!request.type().isFromClient()) {
                throw new ProtocolException(ErrorCode.UNKNOWN_TYPE,
                        "%s is a server-to-client message".formatted(request.type()),
                        request.requestId());
            }
            RequestHandler handler = handlers.get(request.type());
            if (handler == null) {
                throw new ProtocolException(ErrorCode.UNKNOWN_TYPE,
                        "No handler for " + request.type(), request.requestId());
            }
            if (request.type().requiresSession()) {
                refreshSession(state);
            }
            if (request.type().isMutating()) {
                request.requireRequestId();
            }
            return handler.handle(request, state);

        } catch (ProtocolException e) {
            state.recordError();
            LOG.fine(() -> "Protocol error on %s: %s".formatted(state.describe(), e.getMessage()));
            return Message.error(e.errorCode(), e.getMessage(),
                    e.requestId().orElse(request.requestId()));
        } catch (RuntimeException e) {
            state.recordError();
            return translate(e, request, state);
        }
    }

    /**
     * Re-validates the session on every operational request.
     *
     * <p>Checking only at AUTH would leave a connection usable for as long as it stayed open,
     * which defeats session expiry entirely on a device that is never unplugged.</p>
     */
    private void refreshSession(ConnectionState state) {
        Session current = state.requireSession();
        context.authentication().validate(current.token()).ifPresentOrElse(
                state::authenticated,
                () -> {
                    state.clearSession();
                    throw new ProtocolException(ErrorCode.SESSION_EXPIRED,
                            "Session expired; authenticate again");
                });
    }

    // ------------------------------------------------------------------ handlers

    private Message handleHello(Message request, ConnectionState state) {
        String deviceId = request.requireHeader("device");
        String clientVersion = request.headerOrDefault("client", "unknown");
        if (!deviceId.matches("^[A-Za-z0-9][A-Za-z0-9._-]{2,31}$")) {
            throw new ProtocolException(ErrorCode.INVALID_FIELD,
                    "Device id must be 3-32 characters of letters, digits, dot, hyphen "
                            + "or underscore", request.requestId());
        }
        state.completeHandshake(deviceId.toUpperCase(java.util.Locale.ROOT), clientVersion);
        LOG.info(() -> "Handshake from " + state.describe());

        return Message.of(MessageType.WELCOME, request.requestId())
                .header("server-time", Instant.now().toString())
                .header("max-frame-bytes", maxFrameBytes)
                .header("session-idle-seconds", context.sessions().idleTimeout().toSeconds())
                .header("connection-id", state.connectionId())
                .build();
    }

    private Message handleAuth(Message request, ConnectionState state) {
        state.requireDeviceId();
        String username = request.requireHeader("username");
        char[] password = request.requireHeader("password").toCharArray();

        try {
            Session session = context.authentication()
                    .login(username, password, "tcp:" + state.requireDeviceId());
            state.authenticated(session);
            return Message.of(MessageType.AUTH_OK, request.requestId())
                    .header("token", session.token())
                    .header("username", session.username())
                    .header("role", session.user().role().name())
                    .header("display-name", session.user().fullName())
                    .header("user-id", session.userId())
                    .header("expires-at", session.absoluteExpiry().toString())
                    .build();
        } catch (AuthenticationException e) {
            // Uniform message: the service already refused to say which part was wrong.
            throw new ProtocolException(ErrorCode.AUTH_FAILED, e.getMessage(), request.requestId());
        }
    }

    private Message handleScan(Message request, ConnectionState state) {
        Session session = state.requireSession();
        String requestId = request.requireRequestId();
        Instant occurredAt = request.optionalInstant("occurred-at").orElseGet(Instant::now);
        rejectImplausibleClock(occurredAt, requestId);

        ScanResult result = context.custody().recordScan(session, new RecordScanCommand(
                request.requireHeader("tag"),
                parseScanType(request.requireHeader("scan-type"), requestId),
                request.requireHeader("location"),
                state.requireDeviceId(),
                session.userId(),
                occurredAt,
                requestId));

        return Message.of(MessageType.ACK, requestId)
                .header("accepted", "true")
                .header("duplicate", result.duplicate())
                .header("scan-id", result.scan().id())
                .header("case", result.caseReference().map(Object::toString).orElse(null))
                .header("case-status", result.caseStatus().map(Enum::name).orElse(null))
                .header("advanced", result.advancedCase())
                .header("note", result.note())
                .header("server-time", Instant.now().toString())
                .build();
    }

    private Message handleTransfer(Message request, ConnectionState state) {
        Session session = state.requireSession();
        String requestId = request.requireRequestId();
        Instant occurredAt = request.optionalInstant("occurred-at").orElseGet(Instant::now);
        rejectImplausibleClock(occurredAt, requestId);

        // A device may only accept custody for the signed-in user. Allowing a device to name
        // another custodian would let a terminal sign for a colleague who is not present.
        //
        // 'expected-from' is the client's belief about the current holder: absent or "none" means
        // the bag is expected to be unheld. The service refuses the transfer if reality differs,
        // which is how two handhelds reaching for the same located bag are resolved.
        Long expectedFrom = request.header("expected-from")
                .filter(value -> !"none".equalsIgnoreCase(value))
                .map(value -> {
                    try {
                        return Long.parseLong(value.trim());
                    } catch (NumberFormatException e) {
                        throw new ProtocolException(ErrorCode.INVALID_FIELD,
                                "expected-from must be 'none' or a numeric user id", requestId);
                    }
                })
                .orElse(null);

        CustodyTransfer transfer = context.custody().transferCustody(session,
                new TransferCustodyCommand(
                        request.requireHeader("case"),
                        session.userId(),
                        expectedFrom,
                        request.requireHeader("location"),
                        state.requireDeviceId(),
                        request.requireHeader("acknowledgement"),
                        request.header("note").orElse(null),
                        occurredAt,
                        requestId));

        return Message.of(MessageType.ACK, requestId)
                .header("accepted", "true")
                .header("transfer-id", transfer.id())
                .header("case", transfer.caseReference().value())
                .header("custodian", session.username())
                .header("location", transfer.locationCode())
                .header("server-time", Instant.now().toString())
                .build();
    }

    private Message handleDeliver(Message request, ConnectionState state) {
        Session session = state.requireSession();
        String requestId = request.requireRequestId();

        ReleaseRecord receipt = context.deliveries().complete(session,
                request.requireLong("delivery-id"),
                request.header("document").orElse(null),
                request.header("tag-stub").orElse(null),
                requestId);

        return Message.of(MessageType.ACK, requestId)
                .header("accepted", "true")
                .header("case", receipt.caseReference().value())
                .header("receipt", receipt.receiptCode())
                .header("released-at", receipt.releasedAt().toString())
                .build();
    }

    private Message handlePing(Message request, ConnectionState state) {
        return Message.of(MessageType.PONG, request.requestId())
                .header("server-time", Instant.now().toString())
                .header("authenticated", state.isAuthenticated())
                .build();
    }

    private Message handleBye(Message request, ConnectionState state) {
        state.session().ifPresent(session -> context.authentication().logout(session.token()));
        state.clearSession();
        return Message.of(MessageType.GOODBYE, request.requestId())
                .header("detail", "Connection closing at client request")
                .build();
    }

    // ------------------------------------------------------------------ helpers

    private static ScanType parseScanType(String raw, String requestId) {
        try {
            return ScanType.parse(raw);
        } catch (IllegalArgumentException e) {
            throw new ProtocolException(ErrorCode.INVALID_FIELD,
                    "scan-type must be one of SIGHTING, MATCH, STORE, RETRIEVE, LOAD, HANDOVER",
                    requestId);
        }
    }

    /**
     * Refuses a device timestamp far ahead of the server's.
     *
     * <p>A device that is behind is normal — it buffered events while offline. A device far ahead
     * would order its scans after events that have not happened yet, corrupting the trail.</p>
     */
    private static void rejectImplausibleClock(Instant occurredAt, String requestId) {
        if (occurredAt.isAfter(Instant.now().plus(MAX_CLOCK_SKEW))) {
            throw new ProtocolException(ErrorCode.INVALID_FIELD,
                    "occurred-at is more than 5 minutes ahead of the server clock; "
                            + "synchronise the device", requestId);
        }
    }

    /**
     * Maps an application failure onto the protocol's defined error vocabulary.
     *
     * <p>The default branch is deliberately opaque: an unexpected exception returns
     * {@code INTERNAL_ERROR} with a correlation id, and the detail goes to the log. A stack trace
     * or a raw SQL message on the wire tells an attacker about the schema.</p>
     */
    private Message translate(RuntimeException e, Message request, ConnectionState state) {
        String requestId = request.requestId();

        if (e instanceof AuthorizationException authorization) {
            LOG.info(() -> "Denied %s for %s: %s".formatted(
                    request.type(), state.describe(), authorization.getMessage()));
            return Message.error(ErrorCode.NOT_AUTHORISED, authorization.getMessage(), requestId);
        }
        if (e instanceof CustodyConflictException conflict) {
            return Message.error(ErrorCode.CUSTODY_CONFLICT, conflict.getMessage(), requestId);
        }
        if (e instanceof IllegalCaseTransitionException transition) {
            return Message.error(ErrorCode.ILLEGAL_TRANSITION, transition.getMessage(), requestId);
        }
        if (e instanceof ReleaseNotPermittedException refused) {
            return Message.error(ErrorCode.RELEASE_REFUSED, refused.getMessage(), requestId);
        }
        if (e instanceof EntityNotFoundException notFound) {
            return Message.error(ErrorCode.NOT_FOUND, notFound.getMessage(), requestId);
        }
        if (e instanceof ValidationException validation) {
            return Message.error(ErrorCode.VALIDATION_FAILED, validation.getMessage(), requestId);
        }
        if (e instanceof DomainException domain) {
            return Message.error(ErrorCode.VALIDATION_FAILED, domain.getMessage(), requestId);
        }
        if (e instanceof DataAccessException dataAccess) {
            String reference = CorrelationId.currentOrDash();
            LOG.log(Level.WARNING, dataAccess,
                    () -> "Persistence failure serving " + request.type() + " for " + state.describe());
            return Message.error(ErrorCode.INTERNAL_ERROR,
                    "Storage unavailable, retry this request id (reference " + reference + ")",
                    requestId);
        }

        String reference = CorrelationId.currentOrDash();
        LOG.log(Level.SEVERE, e,
                () -> "Unexpected failure serving " + request.type() + " for " + state.describe());
        return Message.error(ErrorCode.INTERNAL_ERROR,
                "Unexpected server error (reference " + reference + ")", requestId);
    }
}
