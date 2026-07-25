package rw.mku.baggage.net.server;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Live view of the connections a server is serving.
 *
 * <p>Exists so the dashboard can answer "which scanners are connected right now" without the
 * server exposing its sockets. Backed by a {@link ConcurrentHashMap} because handler threads
 * register and unregister while request threads read.</p>
 */
public final class ConnectionRegistry {

    private final Map<String, ConnectionState> connections = new ConcurrentHashMap<>();

    public void register(ConnectionState state) {
        connections.put(state.connectionId(), state);
    }

    public void unregister(ConnectionState state) {
        connections.remove(state.connectionId());
    }

    public int activeCount() {
        return connections.size();
    }

    /** Snapshot, newest connection first. */
    public List<ConnectionState> snapshot() {
        return connections.values().stream()
                .sorted(Comparator.comparing(ConnectionState::openedAt).reversed())
                .toList();
    }

    public long authenticatedCount() {
        return connections.values().stream().filter(ConnectionState::isAuthenticated).count();
    }

    public long totalRequestsHandled() {
        return connections.values().stream().mapToLong(ConnectionState::requestsHandled).sum();
    }

    /** Connections with no traffic for longer than the given period. */
    public List<ConnectionState> idleLongerThan(Duration period, Instant now) {
        return connections.values().stream()
                .filter(state -> Duration.between(state.lastActivity(), now).compareTo(period) > 0)
                .toList();
    }

    public void clear() {
        connections.clear();
    }
}
