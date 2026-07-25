package rw.mku.baggage.domain.repository;

import rw.mku.baggage.domain.model.BagTag;
import rw.mku.baggage.domain.model.CaseReference;
import rw.mku.baggage.domain.model.ScanEvent;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Persistence port for the scan trail. */
public interface ScanEventRepository extends Repository<ScanEvent, Long> {

    /**
     * Looks up a previously accepted scan by its idempotency key.
     *
     * <p>The scanner protocol replays a request whose acknowledgement was lost; finding the
     * original here is what turns the replay into a repeated ACK instead of a duplicate row.</p>
     */
    Optional<ScanEvent> findByRequestId(String requestId);

    /** Scan trail for a case, ordered by device time so out-of-order arrivals read correctly. */
    List<ScanEvent> findByCase(CaseReference reference);

    /** Scan trail for a tag that may not yet belong to a case. */
    List<ScanEvent> findByBagTag(BagTag tag, int limit);

    /** Most recent scans across all devices, for the live operations feed. */
    List<ScanEvent> findRecent(int limit);

    /** Scans accepted in a window, used by the reporting service. */
    List<ScanEvent> findBetween(Instant fromInclusive, Instant toExclusive);

    /** Attaches previously unmatched scans to a case once its tag is registered. */
    int attachUnmatchedToCase(BagTag tag, CaseReference reference);
}
