package rw.mku.baggage.net.server;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Bounded, time-limited record of request ids already answered.
 *
 * <p>The database is the real idempotency authority — {@code request_id} is unique on
 * {@code scan_event} and {@code custody_transfer}. This cache is a fast path in front of it: a
 * handheld that lost an acknowledgement retries within seconds, and answering from memory avoids
 * a transaction whose only outcome would be a constraint violation.</p>
 *
 * <p>Bounded in both directions on purpose. A pure LRU would let a slow trickle of requests keep
 * an ancient entry alive for ever; a pure TTL map on a busy server grows without limit between
 * sweeps. Entries therefore expire on age <em>and</em> the oldest is evicted at capacity.</p>
 *
 * <p>Synchronised rather than concurrent: the map is small, held briefly, and access-ordered
 * {@link LinkedHashMap} mutates its structure on every read, which no lock-free structure would
 * survive.</p>
 */
public final class IdempotencyCache {

    private final int capacity;
    private final Duration ttl;
    private final Map<String, CachedReply> entries;

    public IdempotencyCache(int capacity, Duration ttl) {
        if (capacity < 16) {
            throw new IllegalArgumentException("capacity must be at least 16");
        }
        this.capacity = capacity;
        this.ttl = ttl;
        // accessOrder = true makes this an LRU; removeEldestEntry applies the capacity bound.
        this.entries = new LinkedHashMap<>(Math.min(capacity, 1024), 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, CachedReply> eldest) {
                return size() > IdempotencyCache.this.capacity;
            }
        };
    }

    /** The cached reply for a request id, if one was recorded and has not expired. */
    public Optional<String> lookup(String requestId, Instant now) {
        if (requestId == null) {
            return Optional.empty();
        }
        synchronized (entries) {
            CachedReply cached = entries.get(requestId);
            if (cached == null) {
                return Optional.empty();
            }
            if (now.isAfter(cached.storedAt().plus(ttl))) {
                entries.remove(requestId);
                return Optional.empty();
            }
            return Optional.of(cached.response());
        }
    }

    /** Records the reply sent for a request id. */
    public void remember(String requestId, String response, Instant now) {
        if (requestId == null || response == null) {
            return;
        }
        synchronized (entries) {
            entries.put(requestId, new CachedReply(response, now));
        }
    }

    /** Removes expired entries. Called opportunistically, never relied on for correctness. */
    public int purgeExpired(Instant now) {
        synchronized (entries) {
            int before = entries.size();
            entries.values().removeIf(cached -> now.isAfter(cached.storedAt().plus(ttl)));
            return before - entries.size();
        }
    }

    public int size() {
        synchronized (entries) {
            return entries.size();
        }
    }

    public void clear() {
        synchronized (entries) {
            entries.clear();
        }
    }

    /** A previously sent reply, kept with the time it was stored so the TTL can be applied. */
    private record CachedReply(String response, Instant storedAt) {
    }
}
