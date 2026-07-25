package rw.mku.baggage.application;

import rw.mku.baggage.application.command.RecordScanCommand;
import rw.mku.baggage.application.command.ReleaseCaseCommand;
import rw.mku.baggage.application.command.TransferCustodyCommand;
import rw.mku.baggage.application.dto.ScanResult;
import rw.mku.baggage.application.security.Session;
import rw.mku.baggage.domain.CaseStatus;
import rw.mku.baggage.domain.Permission;
import rw.mku.baggage.domain.ScanType;
import rw.mku.baggage.domain.event.CaseEvent;
import rw.mku.baggage.domain.event.CaseEventPublisher;
import rw.mku.baggage.domain.exception.CustodyConflictException;
import rw.mku.baggage.domain.exception.EntityNotFoundException;
import rw.mku.baggage.domain.exception.ReleaseNotPermittedException;
import rw.mku.baggage.domain.exception.ValidationException;
import rw.mku.baggage.domain.model.BagTag;
import rw.mku.baggage.domain.model.BaggageCase;
import rw.mku.baggage.domain.model.CaseReference;
import rw.mku.baggage.domain.model.CustodyTransfer;
import rw.mku.baggage.domain.model.ReleaseRecord;
import rw.mku.baggage.domain.model.ScanEvent;
import rw.mku.baggage.domain.model.User;
import rw.mku.baggage.domain.policy.ReleaseDecision;
import rw.mku.baggage.domain.policy.ReleaseRequest;
import rw.mku.baggage.domain.policy.ReleaseVerificationPolicy;
import rw.mku.baggage.domain.policy.SupervisorApproval;
import rw.mku.baggage.domain.repository.BaggageCaseRepository;
import rw.mku.baggage.domain.repository.CustodyTransferRepository;
import rw.mku.baggage.domain.repository.ReleaseRecordRepository;
import rw.mku.baggage.domain.repository.ScanEventRepository;
import rw.mku.baggage.domain.repository.StorageLocationRepository;
import rw.mku.baggage.domain.repository.UserRepository;
import rw.mku.baggage.infrastructure.persistence.DataAccessException;
import rw.mku.baggage.infrastructure.persistence.Database;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.logging.Logger;

/**
 * The chain-of-custody core: accepting scans, moving custody, and releasing bags.
 *
 * <h2>How "exactly one of two concurrent actors wins" is guaranteed</h2>
 * <p>Three independent mechanisms, each covering the previous one's blind spot:</p>
 * <ol>
 *   <li><b>Row lock.</b> {@code findByReferenceForUpdate} serialises the two transactions at the
 *       database. The loser waits, then reads the state the winner committed — not the stale
 *       state it started from.</li>
 *   <li><b>Business rule on the observed state.</b> Having re-read, the loser's request is
 *       evaluated against reality: the bag is already with that custodian, or already released.
 *       That is what turns "second writer" into a clean, explainable rejection.</li>
 *   <li><b>Constraints.</b> {@code updateIfVersionMatches} plus the unique {@code request_id}
 *       and one-release-per-case constraints reject a duplicate even if a future code path
 *       forgot the lock. Defence in depth: the guarantee should not rest on every caller
 *       remembering to be careful.</li>
 * </ol>
 *
 * <p>Idempotency is separate from conflict. A client that retries after a lost acknowledgement
 * sends the <em>same</em> request id and gets the original result back; two clients competing
 * send different ids and one of them is refused.</p>
 */
public final class CustodyService {

    private static final Logger LOG = Logger.getLogger(CustodyService.class.getName());

    private final Database database;
    private final BaggageCaseRepository cases;
    private final ScanEventRepository scans;
    private final CustodyTransferRepository custody;
    private final ReleaseRecordRepository releases;
    private final StorageLocationRepository locations;
    private final UserRepository users;
    private final ReleaseVerificationPolicy releasePolicy;
    private final CaseEventPublisher events;
    private final AuditTrail audit;

    public CustodyService(Database database,
                          BaggageCaseRepository cases,
                          ScanEventRepository scans,
                          CustodyTransferRepository custody,
                          ReleaseRecordRepository releases,
                          StorageLocationRepository locations,
                          UserRepository users,
                          ReleaseVerificationPolicy releasePolicy,
                          CaseEventPublisher events,
                          AuditTrail audit) {
        this.database = database;
        this.cases = cases;
        this.scans = scans;
        this.custody = custody;
        this.releases = releases;
        this.locations = locations;
        this.users = users;
        this.releasePolicy = releasePolicy;
        this.events = events;
        this.audit = audit;
    }

    // ------------------------------------------------------------------ scans

    /**
     * Accepts a scan, reconciling duplicates and out-of-order arrival.
     *
     * <p>A replayed request id returns the original scan. A read whose device timestamp is older
     * than the newest scan already stored is still recorded — the trail must be complete — but it
     * does not move the case, because a stale read must not "re-locate" a bag that has since
     * been stored, loaded or handed over.</p>
     */
    public ScanResult recordScan(Session actor, RecordScanCommand command) {
        actor.require(Permission.SCAN_SUBMIT);

        BagTag tag = BagTag.of(command.bagTag());
        Instant now = Instant.now();
        if (command.occurredAt() == null) {
            throw ValidationException.of("occurredAt", "is required");
        }

        Outcome outcome = database.inTransaction(connection -> {
            Optional<ScanEvent> replay = scans.findByRequestId(command.requestId());
            if (replay.isPresent()) {
                LOG.fine(() -> "Replayed scan request " + command.requestId());
                return new Outcome(ScanResult.replay(replay.get()), null, null);
            }

            if (locations.findByCode(command.locationCode()).isEmpty()) {
                throw ValidationException.of("locationCode",
                        "'" + command.locationCode() + "' is not a known location");
            }

            Optional<BaggageCase> openCase = cases.findOpenByBagTag(tag);
            CaseReference reference = openCase.map(BaggageCase::reference).orElse(null);

            ScanEvent stored = scans.save(new ScanEvent(null, tag, command.scanType(),
                    command.locationCode(), command.deviceId(), command.operatorId(),
                    reference, command.occurredAt(), now, command.requestId()));

            if (openCase.isEmpty()) {
                audit.recordSuccess(actor.userId(), actor.username(), "SCAN_RECORDED",
                        "SCAN", command.requestId(),
                        "tag=%s type=%s location=%s unmatched"
                                .formatted(tag, command.scanType(), command.locationCode()));
                return new Outcome(ScanResult.unmatched(stored), null, null);
            }

            BaggageCase current = openCase.get();
            boolean stale = isStale(current.reference(), command.occurredAt(), stored.id());
            AdvanceResult advance = stale
                    ? new AdvanceResult(current, false, "Late scan recorded; case not moved")
                    : advanceCase(current, command);

            if (advance.changed()) {
                cases.save(advance.baggageCase());
            }
            audit.recordSuccess(actor.userId(), actor.username(), "SCAN_RECORDED",
                    "CASE", current.reference().value(),
                    "tag=%s type=%s location=%s outcome=%s"
                            .formatted(tag, command.scanType(), command.locationCode(), advance.note()));

            ScanResult result = new ScanResult(stored, false, current.reference(),
                    advance.baggageCase().status(), advance.changed(), advance.note());
            return new Outcome(result, advance.changed() ? advance.baggageCase() : null,
                    advance.changed() ? current.status() : null);
        });

        publishScanEvents(outcome, now, actor.username());
        return outcome.result();
    }

    /** True when a newer scan for this case has already been recorded. */
    private boolean isStale(CaseReference reference, Instant occurredAt, Long thisScanId) {
        return scans.findByCase(reference).stream()
                .filter(existing -> !existing.id().equals(thisScanId))
                .map(ScanEvent::occurredAt)
                .anyMatch(occurredAt::isBefore);
    }

    /**
     * Applies the automatic lifecycle effect of a scan.
     *
     * <p>Only a custody-relevant scan can move a case: a bare belt SIGHTING enriches the trail
     * but must never mark a bag "located", because duplicated belt reads are routine.</p>
     */
    private AdvanceResult advanceCase(BaggageCase current, RecordScanCommand command) {
        if (!command.scanType().isCustodyRelevant()) {
            return new AdvanceResult(current, false, "Sighting recorded; advisory only");
        }

        return switch (command.scanType()) {
            case MATCH -> {
                if (current.status() == CaseStatus.REPORTED) {
                    // A match on an unstarted case: open the search and locate it in one step.
                    yield new AdvanceResult(
                            current.beginSearch().markLocated(command.locationCode(), command.occurredAt()),
                            true, "Case located");
                }
                if (current.status() == CaseStatus.SEARCHING) {
                    yield new AdvanceResult(
                            current.markLocated(command.locationCode(), command.occurredAt()),
                            true, "Case located");
                }
                yield new AdvanceResult(current, false,
                        "Match recorded; case already " + current.status());
            }
            case STORE, RETRIEVE, LOAD -> {
                if (current.status().holdsPhysicalBag()) {
                    yield new AdvanceResult(current.withLocation(command.locationCode()), true,
                            "Location updated to " + command.locationCode());
                }
                yield new AdvanceResult(current, false,
                        "Movement recorded; case is " + current.status() + ", not in custody");
            }
            case HANDOVER -> new AdvanceResult(current, false,
                    "Handover scan recorded; release must be confirmed at a desk");
            case SIGHTING -> new AdvanceResult(current, false, "Sighting recorded");
        };
    }

    private void publishScanEvents(Outcome outcome, Instant now, String actorName) {
        events.publish(new CaseEvent.ScanRecorded(outcome.result().scan(),
                outcome.result().isMatched(), now));
        if (outcome.movedCase() != null) {
            events.publish(new CaseEvent.CaseStatusChanged(outcome.movedCase(),
                    outcome.previousStatus(), outcome.movedCase().status(), actorName, now));
        }
    }

    // ------------------------------------------------------------------ custody transfer

    /**
     * Moves custody of a bag to a new custodian.
     *
     * @throws CustodyConflictException when another actor changed custody first
     */
    public CustodyTransfer transferCustody(Session actor, TransferCustodyCommand command) {
        actor.require(Permission.CUSTODY_TRANSFER);
        CaseReference reference = CaseReference.of(command.caseReference());
        Instant now = Instant.now();

        TransferOutcome outcome;
        try {
            outcome = database.inTransaction(connection -> {
                Optional<CustodyTransfer> replay = custody.findByRequestId(command.requestId());
                if (replay.isPresent()) {
                    LOG.fine(() -> "Replayed custody request " + command.requestId());
                    return new TransferOutcome(replay.get(), null, true);
                }

                // (1) Serialise competing transactions on this case.
                BaggageCase current = cases.findByReferenceForUpdate(reference)
                        .orElseThrow(() -> new EntityNotFoundException("Case", command.caseReference()));
                long observedVersion = current.version();

                if (locations.findByCode(command.locationCode()).isEmpty()) {
                    throw ValidationException.of("locationCode",
                            "'" + command.locationCode() + "' is not a known location");
                }
                User accepting = users.findById(command.toCustodianId())
                        .orElseThrow(() -> new EntityNotFoundException("User", command.toCustodianId()));
                if (!accepting.can(Permission.CUSTODY_TRANSFER)) {
                    throw ValidationException.of("toCustodianId",
                            "%s is not permitted to hold baggage".formatted(accepting.username()));
                }

                // (2) Judge the request against the state the lock just revealed.
                if (current.status() != CaseStatus.LOCATED && current.status() != CaseStatus.IN_CUSTODY) {
                    throw new CustodyConflictException(reference.value(),
                            "case is %s and cannot change custodian".formatted(current.status()));
                }
                if (current.custodian().filter(held -> held == command.toCustodianId()).isPresent()) {
                    throw new CustodyConflictException(reference.value(),
                            "%s already holds this bag".formatted(accepting.username()));
                }

                // Compare-and-set on the custody fact: the client said who it believed held the
                // bag, and that belief must still be true. This is what decides a race between
                // several handlers reaching for the same located bag — the first commits, and the
                // rest find a holder where they expected none.
                Long actualHolder = current.currentCustodianId();
                if (!java.util.Objects.equals(actualHolder, command.expectedFromCustodian())) {
                    throw new CustodyConflictException(reference.value(),
                            "expected the bag to be held by %s but it is held by %s".formatted(
                                    describeHolder(command.expectedFromCustodian()),
                                    describeHolder(actualHolder)));
                }

                Long handingOver = current.currentCustodianId();
                BaggageCase moved = current.acceptCustody(command.toCustodianId(), command.locationCode());

                // (3) Optimistic check: defence in depth behind the row lock.
                BaggageCase saved = cases.updateIfVersionMatches(moved, observedVersion)
                        .orElseThrow(() -> new CustodyConflictException(reference.value(),
                                "case was modified concurrently (version " + observedVersion + ")"));

                CustodyTransfer link = custody.save(new CustodyTransfer(null, reference,
                        handingOver, command.toCustodianId(), command.locationCode(),
                        command.deviceId(), command.acknowledgement(), command.note(),
                        command.occurredAt() == null ? now : command.occurredAt(), now,
                        command.requestId()));

                audit.recordSuccess(actor.userId(), actor.username(), "CUSTODY_TRANSFERRED",
                        "CASE", reference.value(),
                        "from=%s to=%s at=%s status=%s".formatted(
                                handingOver == null ? "none" : handingOver,
                                accepting.username(), command.locationCode(), saved.status()));
                return new TransferOutcome(link, saved, false);
            });
        } catch (DataAccessException e) {
            // The unique request_id constraint fired: a genuine duplicate submission.
            if (e.isConstraintViolation()) {
                throw new CustodyConflictException(command.caseReference(),
                        "duplicate request id " + command.requestId());
            }
            throw e;
        }

        if (!outcome.replayed()) {
            LOG.info(() -> "Custody of " + reference + " moved to user " + command.toCustodianId());
            events.publish(new CaseEvent.CustodyChanged(outcome.baggageCase(), outcome.transfer(), now));
        }
        return outcome.transfer();
    }

    /** IN_CUSTODY to READY_FOR_RELEASE once the bag has been verified and staged. */
    public BaggageCase markReadyForRelease(Session actor, String reference) {
        actor.require(Permission.CUSTODY_TRANSFER);
        CaseReference parsed = CaseReference.of(reference);
        Instant now = Instant.now();

        Staged staged = database.inTransaction(connection -> {
            BaggageCase current = cases.findByReferenceForUpdate(parsed)
                    .orElseThrow(() -> new EntityNotFoundException("Case", reference));
            long version = current.version();
            BaggageCase moved = current.markReadyForRelease();
            BaggageCase saved = cases.updateIfVersionMatches(moved, version)
                    .orElseThrow(() -> new CustodyConflictException(reference,
                            "case was modified concurrently"));
            audit.recordSuccess(actor.userId(), actor.username(), "READY_FOR_RELEASE",
                    "CASE", reference, "staged at " + saved.currentLocation());
            return new Staged(saved, current.status());
        });

        events.publish(new CaseEvent.CaseStatusChanged(staged.baggageCase(), staged.from(),
                staged.baggageCase().status(), actor.username(), now));
        return staged.baggageCase();
    }

    // ------------------------------------------------------------------ release

    /**
     * Verifies and performs a release.
     *
     * <p>The policy decision is a sealed type, so this {@code switch} is exhaustive by compiler
     * proof: a future outcome cannot be silently treated as approval.</p>
     *
     * @throws ReleaseNotPermittedException when verification fails or an exception is unsigned
     * @throws CustodyConflictException     when another actor released the bag first
     */
    public ReleaseRecord release(Session actor, ReleaseCaseCommand command) {
        actor.require(Permission.RELEASE_STANDARD);
        CaseReference reference = CaseReference.of(command.caseReference());
        Instant now = Instant.now();
        SupervisorApproval approval = buildApproval(actor, command);

        ReleaseOutcome outcome;
        try {
            outcome = database.inTransaction(connection -> {
                if (releases.findByCase(reference).isPresent()) {
                    throw new CustodyConflictException(reference.value(),
                            "the bag has already been released");
                }

                BaggageCase current = cases.findByReferenceForUpdate(reference)
                        .orElseThrow(() -> new EntityNotFoundException("Case", command.caseReference()));
                long version = current.version();

                ReleaseRequest request = new ReleaseRequest(current, command.presentedDocument(),
                        command.presentedTagStub(), command.identityConfirmed(), approval, now);
                ReleaseDecision decision = releasePolicy.verify(request);

                return switch (decision) {
                    case ReleaseDecision.Refused refused -> {
                        audit.recordDenied(actor.userId(), actor.username(), "RELEASE_REFUSED",
                                "CASE", reference.value(), refused.reason());
                        throw new ReleaseNotPermittedException(reference.value(), refused.reason());
                    }
                    case ReleaseDecision.RequiresSupervisorApproval escalation -> {
                        audit.recordDenied(actor.userId(), actor.username(), "RELEASE_ESCALATED",
                                "CASE", reference.value(),
                                "missing=" + String.join(",", escalation.missingChecks()));
                        yield new ReleaseOutcome(null, current, escalation, null);
                    }
                    case ReleaseDecision.Approved approved -> {
                        BaggageCase released = current.release(now);
                        BaggageCase saved = cases.updateIfVersionMatches(released, version)
                                .orElseThrow(() -> new CustodyConflictException(reference.value(),
                                        "case was modified concurrently"));

                        ReleaseRecord receipt = releases.save(new ReleaseRecord(null, reference,
                                actor.userId(), approved.summary(), releasePolicy.name(),
                                approval == null ? null : approval.supervisorId(),
                                approval == null ? null : approval.reason(),
                                ReleaseRecord.newReceiptCode(reference, now), now));

                        audit.recordSuccess(actor.userId(), actor.username(),
                                approval == null ? "RELEASE_COMPLETED" : "RELEASE_EXCEPTIONAL",
                                "CASE", reference.value(),
                                "decision=%s policy=%s receipt=%s".formatted(
                                        approved.summary(), releasePolicy.name(), receipt.receiptCode()));
                        yield new ReleaseOutcome(receipt, saved, approved, null);
                    }
                };
            });
        } catch (DataAccessException e) {
            if (e.isConstraintViolation()) {
                throw new CustodyConflictException(command.caseReference(),
                        "a release for this case already exists");
            }
            throw e;
        }

        if (outcome.decision() instanceof ReleaseDecision.RequiresSupervisorApproval escalation) {
            events.publish(new CaseEvent.ReleaseEscalated(outcome.baggageCase(),
                    String.join(",", escalation.missingChecks()), actor.username(), now));
            throw new ReleaseNotPermittedException(reference.value(),
                    "supervisor approval required for: " + String.join(", ", escalation.missingChecks()));
        }

        LOG.info(() -> "Case " + reference + " released with receipt " + outcome.receipt().receiptCode());
        events.publish(new CaseEvent.CaseReleased(outcome.baggageCase(),
                outcome.receipt().decision(), actor.username(), now));
        return outcome.receipt();
    }

    /** Renders a custodian id for a conflict message; ids, never names, to avoid a lookup here. */
    private static String describeHolder(Long custodianId) {
        return custodianId == null ? "nobody" : "user #" + custodianId;
    }

    /** Builds and checks the supervisor approval, if the command carries one. */
    private SupervisorApproval buildApproval(Session actor, ReleaseCaseCommand command) {
        if (!command.hasSupervisorApproval()) {
            return null;
        }
        // Only a supervisor may sign an exception, and the signer is verified against the
        // database rather than trusted from the request.
        User supervisor = database.readOnly(c -> users.findById(command.supervisorId()))
                .orElseThrow(() -> new EntityNotFoundException("User", command.supervisorId()));
        if (!supervisor.can(Permission.RELEASE_EXCEPTIONAL_APPROVE)) {
            throw ValidationException.of("supervisorId",
                    "%s may not approve an exceptional release".formatted(supervisor.username()));
        }
        Instant approvedAt = command.supervisorApprovedAt() == null
                ? Instant.now() : command.supervisorApprovedAt();
        return new SupervisorApproval(supervisor.id(), supervisor.fullName(),
                command.supervisorReason(), approvedAt);
    }

    /** READY_FOR_RELEASE back to IN_CUSTODY when verification fails at the desk. */
    public BaggageCase returnToCustody(Session actor, String reference, String reason) {
        actor.require(Permission.CUSTODY_TRANSFER);
        CaseReference parsed = CaseReference.of(reference);
        Instant now = Instant.now();

        Staged staged = database.inTransaction(connection -> {
            BaggageCase current = cases.findByReferenceForUpdate(parsed)
                    .orElseThrow(() -> new EntityNotFoundException("Case", reference));
            long version = current.version();
            BaggageCase moved = current.returnToCustody();
            BaggageCase saved = cases.updateIfVersionMatches(moved, version)
                    .orElseThrow(() -> new CustodyConflictException(reference,
                            "case was modified concurrently"));
            audit.recordSuccess(actor.userId(), actor.username(), "RELEASE_ABANDONED",
                    "CASE", reference, reason);
            return new Staged(saved, current.status());
        });

        events.publish(new CaseEvent.CaseStatusChanged(staged.baggageCase(), staged.from(),
                staged.baggageCase().status(), actor.username(), now));
        return staged.baggageCase();
    }

    // ------------------------------------------------------------------ reads

    public List<CustodyTransfer> chainFor(Session actor, String reference) {
        actor.require(Permission.CUSTODY_VIEW);
        CaseReference parsed = CaseReference.of(reference);
        return database.readOnly(c -> custody.findByCase(parsed));
    }

    public List<CustodyTransfer> heldBy(Session actor, long custodianId) {
        actor.require(Permission.CUSTODY_VIEW);
        return database.readOnly(c -> custody.findCurrentlyHeldBy(custodianId));
    }

    public List<ScanEvent> recentScans(Session actor, int limit) {
        actor.require(Permission.CASE_VIEW);
        return database.readOnly(c -> scans.findRecent(limit));
    }

    public Optional<ReleaseRecord> receiptFor(Session actor, String reference) {
        actor.require(Permission.CASE_VIEW);
        CaseReference parsed = CaseReference.of(reference);
        return database.readOnly(c -> releases.findByCase(parsed));
    }

    // ------------------------------------------------------------------ internal carriers

    private record Outcome(ScanResult result, BaggageCase movedCase, CaseStatus previousStatus) {
    }

    private record AdvanceResult(BaggageCase baggageCase, boolean changed, String note) {
    }

    private record TransferOutcome(CustodyTransfer transfer, BaggageCase baggageCase, boolean replayed) {
    }

    private record Staged(BaggageCase baggageCase, CaseStatus from) {
    }

    private record ReleaseOutcome(ReleaseRecord receipt, BaggageCase baggageCase,
                                  ReleaseDecision decision, String unused) {
    }
}
