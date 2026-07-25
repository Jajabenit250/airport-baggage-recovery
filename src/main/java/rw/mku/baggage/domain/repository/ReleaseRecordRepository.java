package rw.mku.baggage.domain.repository;

import rw.mku.baggage.domain.model.CaseReference;
import rw.mku.baggage.domain.model.ReleaseRecord;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Persistence port for release receipts. */
public interface ReleaseRecordRepository extends Repository<ReleaseRecord, Long> {

    Optional<ReleaseRecord> findByCase(CaseReference reference);

    Optional<ReleaseRecord> findByReceiptCode(String receiptCode);

    /** Exceptional releases in a window — the supervisor dashboard's compliance view. */
    List<ReleaseRecord> findExceptionalBetween(Instant fromInclusive, Instant toExclusive);

    List<ReleaseRecord> findBetween(Instant fromInclusive, Instant toExclusive);
}
