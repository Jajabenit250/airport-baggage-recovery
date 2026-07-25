package rw.mku.baggage.domain.repository;

import rw.mku.baggage.domain.model.BagTag;
import rw.mku.baggage.domain.model.BaggageCase;
import rw.mku.baggage.domain.model.CaseReference;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/** Persistence port for the {@link BaggageCase} aggregate. */
public interface BaggageCaseRepository extends Repository<BaggageCase, Long> {

    Optional<BaggageCase> findByReference(CaseReference reference);

    /** Cases raised against a licence plate. More than one is possible across seasons. */
    List<BaggageCase> findByBagTag(BagTag tag);

    /** Any still-open case for this tag — used to reject duplicate registrations. */
    Optional<BaggageCase> findOpenByBagTag(BagTag tag);

    List<BaggageCase> search(CaseQuery query);

    long countMatching(CaseQuery query);

    /**
     * Loads the case and takes a write lock on its row for the rest of the transaction.
     *
     * <p>This is the primitive behind "two concurrent transfers cannot both succeed": the second
     * caller blocks here until the first commits, then re-reads the updated row and loses the
     * version check.</p>
     */
    Optional<BaggageCase> findByReferenceForUpdate(CaseReference reference);

    /**
     * Applies a state change only if the stored version still matches.
     *
     * @return the saved case with its new version, or empty when another actor won the race
     */
    Optional<BaggageCase> updateIfVersionMatches(BaggageCase modified, long expectedVersion);

    /** Next value of the per-station, per-year case sequence. */
    long nextCaseSequence(String stationCode, LocalDate date);
}
