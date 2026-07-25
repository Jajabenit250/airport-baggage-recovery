package rw.mku.baggage.domain.model;

import rw.mku.baggage.domain.CaseStatus;
import rw.mku.baggage.domain.MishandlingType;
import rw.mku.baggage.domain.Priority;
import rw.mku.baggage.domain.exception.IllegalCaseTransitionException;
import rw.mku.baggage.domain.exception.ValidationException;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * Aggregate root of the recovery workflow: one mishandled bag, from report to release.
 *
 * <p>The type is a record, so every field is final and no caller can reach in and mutate a
 * case. Progress is expressed by returning a <em>new</em> instance from a named transition
 * method ({@link #beginSearch}, {@link #markLocated}, {@link #acceptCustody} …), each of which
 * checks the state machine in {@link CaseStatus} first. Two consequences matter:</p>
 * <ul>
 *   <li>An illegal transition throws before the service opens a transaction, so it can never
 *       leave a partial write behind.</li>
 *   <li>A case instance can be handed to the Swing table model, a servlet view and a TCP
 *       handler at the same time without defensive copying or locking.</li>
 * </ul>
 *
 * <p>{@code version} carries optimistic-lock state. The repository updates
 * {@code WHERE id = ? AND version = ?}; a zero row count means another actor moved the same bag
 * first and the loser is rejected with a custody conflict.</p>
 *
 * @param id                 surrogate key, null before persistence
 * @param reference          human-facing case reference
 * @param bagTag             licence plate of the bag
 * @param passenger          owner of the bag
 * @param flight             flight the bag should have travelled on
 * @param mishandlingType    how the bag was mishandled
 * @param status             lifecycle state
 * @param priority           search priority
 * @param description        agent's description of the bag
 * @param damageReport       evidence, required for damaged or pilfered bags
 * @param currentCustodianId user currently holding the bag, null unless in custody
 * @param currentLocation    where the bag is, null until located
 * @param reportedAt         when the passenger reported the case
 * @param locatedAt          when the bag was first matched, null until located
 * @param releasedAt         when the bag was handed over, null until released
 * @param closedAt           when the case was closed, null until closed
 * @param openedBy           username of the agent who registered the case
 * @param version            optimistic-lock version
 */
public record BaggageCase(Long id,
                          CaseReference reference,
                          BagTag bagTag,
                          Passenger passenger,
                          FlightSegment flight,
                          MishandlingType mishandlingType,
                          CaseStatus status,
                          Priority priority,
                          String description,
                          DamageReport damageReport,
                          Long currentCustodianId,
                          String currentLocation,
                          Instant reportedAt,
                          Instant locatedAt,
                          Instant releasedAt,
                          Instant closedAt,
                          String openedBy,
                          long version) {

    public BaggageCase {
        var errors = new ValidationException.Collector();
        description = description == null ? null : description.trim();
        currentLocation = currentLocation == null ? null : currentLocation.trim().toUpperCase(java.util.Locale.ROOT);

        errors.check(reference != null, "reference", "is required");
        errors.check(bagTag != null, "bagTag", "is required");
        errors.check(passenger != null, "passenger", "is required");
        errors.check(flight != null, "flight", "is required");
        errors.check(mishandlingType != null, "mishandlingType", "is required");
        errors.check(status != null, "status", "is required");
        errors.check(priority != null, "priority", "is required");
        errors.check(description != null && description.length() >= 5 && description.length() <= 1000,
                "description", "must be 5-1000 characters describing the bag");
        errors.check(reportedAt != null, "reportedAt", "is required");
        errors.check(openedBy != null && !openedBy.isBlank(), "openedBy", "is required");
        errors.check(version >= 0, "version", "cannot be negative");

        // Evidence rule: a damaged or pilfered bag is not a valid case without evidence.
        if (mishandlingType != null && mishandlingType.requiresEvidence()) {
            errors.check(damageReport != null, "damageReport",
                    "is required for %s cases".formatted(mishandlingType.label().toLowerCase(java.util.Locale.ROOT)));
        }
        // State/data consistency: a state that implies data must carry that data.
        if (status != null) {
            errors.check(!status.holdsPhysicalBag() || currentCustodianId != null,
                    "currentCustodianId", "is required while the bag is in custody");
            errors.check(!status.holdsPhysicalBag() || currentLocation != null,
                    "currentLocation", "is required while the bag is in custody");
            errors.check(status != CaseStatus.RELEASED || releasedAt != null,
                    "releasedAt", "is required once the bag is released");
            errors.check(status != CaseStatus.CLOSED || closedAt != null,
                    "closedAt", "is required once the case is closed");
        }
        errors.throwIfInvalid("Baggage case");
    }

    // ---------------------------------------------------------------- construction

    /** Registers a brand new case in {@link CaseStatus#REPORTED}. */
    public static BaggageCase register(CaseReference reference,
                                       BagTag bagTag,
                                       Passenger passenger,
                                       FlightSegment flight,
                                       MishandlingType mishandlingType,
                                       Priority priority,
                                       String description,
                                       DamageReport damageReport,
                                       String openedBy,
                                       Instant reportedAt) {
        return new BaggageCase(null, reference, bagTag, passenger, flight, mishandlingType,
                CaseStatus.REPORTED, priority, description, damageReport,
                null, null, reportedAt, null, null, null, openedBy, 0L);
    }

    // ---------------------------------------------------------------- accessors

    public Optional<Long> identity() {
        return Optional.ofNullable(id);
    }

    public Optional<Long> custodian() {
        return Optional.ofNullable(currentCustodianId);
    }

    public Optional<String> location() {
        return Optional.ofNullable(currentLocation);
    }

    public Optional<DamageReport> evidence() {
        return Optional.ofNullable(damageReport);
    }

    public Optional<Instant> located() {
        return Optional.ofNullable(locatedAt);
    }

    public Optional<Instant> released() {
        return Optional.ofNullable(releasedAt);
    }

    public Optional<Instant> closed() {
        return Optional.ofNullable(closedAt);
    }

    /** How long the case has been open, or how long it took to release. */
    public Duration age(Instant now) {
        Instant end = releasedAt != null ? releasedAt : (closedAt != null ? closedAt : now);
        return Duration.between(reportedAt, end);
    }

    /** Report-to-release duration, present only for cases that reached the passenger. */
    public Optional<Duration> recoveryTime() {
        return released().map(r -> Duration.between(reportedAt, r));
    }

    /** True when an open case has blown through the service target for its priority. */
    public boolean isOverdue(Instant now) {
        return status.isOpen() && age(now).compareTo(priority.searchTarget()) > 0;
    }

    public boolean isOpen() {
        return status.isOpen();
    }

    // ---------------------------------------------------------------- transitions

    private BaggageCase moveTo(CaseStatus target,
                               Long custodianId,
                               String location,
                               Instant locatedTime,
                               Instant releasedTime,
                               Instant closedTime) {
        if (!status.canTransitionTo(target)) {
            throw new IllegalCaseTransitionException(status, target);
        }
        return new BaggageCase(id, reference, bagTag, passenger, flight, mishandlingType,
                target, priority, description, damageReport, custodianId, location,
                reportedAt, locatedTime, releasedTime, closedTime, openedBy, version);
    }

    /** REPORTED to SEARCHING once tracing starts. */
    public BaggageCase beginSearch() {
        return moveTo(CaseStatus.SEARCHING, currentCustodianId, currentLocation,
                locatedAt, releasedAt, closedAt);
    }

    /** SEARCHING to LOCATED when a custody-relevant scan matches the tag. */
    public BaggageCase markLocated(String locationCode, Instant when) {
        if (locationCode == null || locationCode.isBlank()) {
            throw ValidationException.of("locationCode", "is required to locate a bag");
        }
        return moveTo(CaseStatus.LOCATED, currentCustodianId, locationCode,
                locatedAt == null ? when : locatedAt, releasedAt, closedAt);
    }

    /** LOCATED to SEARCHING when a follow-up scan disproves the match. */
    public BaggageCase reopenSearch() {
        return moveTo(CaseStatus.SEARCHING, null, null, locatedAt, releasedAt, closedAt);
    }

    /**
     * LOCATED to IN_CUSTODY, or a custodian-to-custodian handover while already IN_CUSTODY.
     * The service pairs this with a database row lock so only one of two racing callers wins.
     */
    public BaggageCase acceptCustody(long custodianId, String locationCode) {
        if (locationCode == null || locationCode.isBlank()) {
            throw ValidationException.of("locationCode", "is required to accept custody");
        }
        if (status == CaseStatus.IN_CUSTODY) {
            // Same-state handover: legal, but only between different custodians.
            if (Long.valueOf(custodianId).equals(currentCustodianId)) {
                throw new ValidationException(
                        "Case %s is already held by that custodian".formatted(reference));
            }
            return new BaggageCase(id, reference, bagTag, passenger, flight, mishandlingType,
                    CaseStatus.IN_CUSTODY, priority, description, damageReport, custodianId,
                    locationCode, reportedAt, locatedAt, releasedAt, closedAt, openedBy, version);
        }
        return moveTo(CaseStatus.IN_CUSTODY, custodianId, locationCode,
                locatedAt, releasedAt, closedAt);
    }

    /** IN_CUSTODY to READY_FOR_RELEASE once verification or supervisor approval succeeds. */
    public BaggageCase markReadyForRelease() {
        return moveTo(CaseStatus.READY_FOR_RELEASE, currentCustodianId, currentLocation,
                locatedAt, releasedAt, closedAt);
    }

    /** READY_FOR_RELEASE back to IN_CUSTODY when passenger verification fails at the desk. */
    public BaggageCase returnToCustody() {
        return moveTo(CaseStatus.IN_CUSTODY, currentCustodianId, currentLocation,
                locatedAt, releasedAt, closedAt);
    }

    /** READY_FOR_RELEASE to RELEASED. Custody leaves the system with the passenger. */
    public BaggageCase release(Instant when) {
        return moveTo(CaseStatus.RELEASED, null, currentLocation, locatedAt, when, closedAt);
    }

    /** Terminal close, either after release or as a write-off from an earlier state. */
    public BaggageCase close(Instant when) {
        return moveTo(CaseStatus.CLOSED, null, currentLocation, locatedAt, releasedAt, when);
    }

    // ---------------------------------------------------------------- controlled edits

    public BaggageCase withId(long assignedId) {
        return new BaggageCase(assignedId, reference, bagTag, passenger, flight, mishandlingType,
                status, priority, description, damageReport, currentCustodianId, currentLocation,
                reportedAt, locatedAt, releasedAt, closedAt, openedBy, version);
    }

    public BaggageCase withVersion(long newVersion) {
        return new BaggageCase(id, reference, bagTag, passenger, flight, mishandlingType,
                status, priority, description, damageReport, currentCustodianId, currentLocation,
                reportedAt, locatedAt, releasedAt, closedAt, openedBy, newVersion);
    }

    public BaggageCase withPriority(Priority newPriority) {
        if (newPriority == null) {
            throw ValidationException.of("priority", "is required");
        }
        return new BaggageCase(id, reference, bagTag, passenger, flight, mishandlingType,
                status, newPriority, description, damageReport, currentCustodianId, currentLocation,
                reportedAt, locatedAt, releasedAt, closedAt, openedBy, version);
    }

    public BaggageCase withPassenger(Passenger corrected) {
        return new BaggageCase(id, reference, bagTag, corrected, flight, mishandlingType,
                status, priority, description, damageReport, currentCustodianId, currentLocation,
                reportedAt, locatedAt, releasedAt, closedAt, openedBy, version);
    }

    public BaggageCase withDescription(String corrected) {
        return new BaggageCase(id, reference, bagTag, passenger, flight, mishandlingType,
                status, priority, corrected, damageReport, currentCustodianId, currentLocation,
                reportedAt, locatedAt, releasedAt, closedAt, openedBy, version);
    }

    public BaggageCase withDamageReport(DamageReport report) {
        return new BaggageCase(id, reference, bagTag, passenger, flight, mishandlingType,
                status, priority, description, report, currentCustodianId, currentLocation,
                reportedAt, locatedAt, releasedAt, closedAt, openedBy, version);
    }

    /** Records a new physical location without changing custody, e.g. a rack move by the holder. */
    public BaggageCase withLocation(String locationCode) {
        if (locationCode == null || locationCode.isBlank()) {
            throw ValidationException.of("locationCode", "is required");
        }
        return new BaggageCase(id, reference, bagTag, passenger, flight, mishandlingType,
                status, priority, description, damageReport, currentCustodianId, locationCode,
                reportedAt, locatedAt, releasedAt, closedAt, openedBy, version);
    }

    @Override
    public String toString() {
        return "BaggageCase[%s, tag=%s, status=%s, priority=%s, v%d]"
                .formatted(reference, bagTag, status, priority, version);
    }
}
