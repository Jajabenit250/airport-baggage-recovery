package rw.mku.baggage.net.protocol;

import java.util.Locale;
import java.util.Set;

/**
 * Message types in the Baggage Recovery Protocol (BRP).
 *
 * <p>Each constant declares whether it comes from the client, whether it needs an authenticated
 * session, and whether it mutates state (and therefore must carry an idempotency key). Encoding
 * those three facts on the enum means the dispatcher enforces them uniformly instead of each
 * handler remembering to.</p>
 */
public enum MessageType {

    // ---- client to server ----
    /** First frame on a connection: declares client version and device identity. */
    HELLO(Direction.CLIENT, false, false),

    /** Presents credentials and receives a session token. */
    AUTH(Direction.CLIENT, false, false),

    /** Submits a tag read. */
    SCAN(Direction.CLIENT, true, true),

    /** Accepts custody of a bag. */
    TRANSFER(Direction.CLIENT, true, true),

    /** Courier confirms handover at the delivery address. */
    DELIVER(Direction.CLIENT, true, true),

    /** Keep-alive. */
    PING(Direction.CLIENT, false, false),

    /** Orderly disconnect. */
    BYE(Direction.CLIENT, false, false),

    // ---- server to client ----
    /** Response to HELLO: negotiated limits and server time. */
    WELCOME(Direction.SERVER, false, false),

    /** Response to AUTH: session token, role and expiry. */
    AUTH_OK(Direction.SERVER, false, false),

    /** Successful acknowledgement of a mutating request. */
    ACK(Direction.SERVER, false, false),

    /** Defined failure, carrying an {@link ErrorCode}. */
    ERROR(Direction.SERVER, false, false),

    /** Response to PING. */
    PONG(Direction.SERVER, false, false),

    /** Response to BYE, or an unsolicited shutdown notice. */
    GOODBYE(Direction.SERVER, false, false);

    /** Which side legitimately sends a message type. */
    public enum Direction { CLIENT, SERVER }

    private final Direction direction;
    private final boolean requiresSession;
    private final boolean mutating;

    MessageType(Direction direction, boolean requiresSession, boolean mutating) {
        this.direction = direction;
        this.requiresSession = requiresSession;
        this.mutating = mutating;
    }

    public Direction direction() {
        return direction;
    }

    public boolean requiresSession() {
        return requiresSession;
    }

    /** Mutating requests must carry a {@code Request-Id} and are checked against the replay cache. */
    public boolean isMutating() {
        return mutating;
    }

    public boolean isFromClient() {
        return direction == Direction.CLIENT;
    }

    /** Types a server will accept. Anything else is answered with {@link ErrorCode#UNKNOWN_TYPE}. */
    public static Set<MessageType> serverAccepts() {
        return Set.of(HELLO, AUTH, SCAN, TRANSFER, DELIVER, PING, BYE);
    }

    /**
     * Parses a type name from the wire.
     *
     * @throws ProtocolException with {@link ErrorCode#UNKNOWN_TYPE} for anything unrecognised
     */
    public static MessageType parse(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new ProtocolException(ErrorCode.MISSING_FIELD, "Message type is missing");
        }
        try {
            return valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            // The unknown name is not echoed back; only its length is safe to mention.
            throw new ProtocolException(ErrorCode.UNKNOWN_TYPE,
                    "Unsupported message type (%d characters)".formatted(raw.trim().length()));
        }
    }
}
