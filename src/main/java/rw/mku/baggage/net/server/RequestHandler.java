package rw.mku.baggage.net.server;

import rw.mku.baggage.net.protocol.Message;

/**
 * Handles one protocol message type.
 *
 * <p>The Command pattern: each request type is an object that knows how to execute itself, and
 * {@link RequestDispatcher} holds a table of them. The alternative — a {@code switch} inside the
 * connection loop — mixes protocol transport with business dispatch and grows a new branch for
 * every message type. Here, adding a message type means adding a handler and one table entry,
 * and every handler is testable without a socket.</p>
 *
 * <p>A handler receives an already-parsed, already-authorised request and returns the reply to
 * send. It never touches the socket, and it never catches its own domain exceptions: the
 * dispatcher translates those into defined protocol errors in one place, so no handler can
 * invent its own error vocabulary.</p>
 */
@FunctionalInterface
public interface RequestHandler {

    /**
     * Executes the request.
     *
     * @param request the parsed request
     * @param state   connection state, for device identity and the authenticated session
     * @return the reply to send back
     */
    Message handle(Message request, ConnectionState state);
}
