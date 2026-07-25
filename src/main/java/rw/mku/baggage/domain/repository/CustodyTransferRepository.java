package rw.mku.baggage.domain.repository;

import rw.mku.baggage.domain.model.CaseReference;
import rw.mku.baggage.domain.model.CustodyTransfer;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Persistence port for the chain of custody.
 *
 * <p>There is deliberately no update or delete beyond what {@link Repository} declares: the chain
 * is append-only, and the JDBC implementation refuses attempts to rewrite an existing link.</p>
 */
public interface CustodyTransferRepository extends Repository<CustodyTransfer, Long> {

    Optional<CustodyTransfer> findByRequestId(String requestId);

    /** Full chain for a case, oldest first. */
    List<CustodyTransfer> findByCase(CaseReference reference);

    /** The most recent link, i.e. who holds the bag now. */
    Optional<CustodyTransfer> findLatestForCase(CaseReference reference);

    /** Everything a custodian currently holds, for the "my bags" view. */
    List<CustodyTransfer> findCurrentlyHeldBy(long custodianId);

    List<CustodyTransfer> findBetween(Instant fromInclusive, Instant toExclusive);
}
