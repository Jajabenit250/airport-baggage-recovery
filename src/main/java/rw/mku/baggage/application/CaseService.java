package rw.mku.baggage.application;

import rw.mku.baggage.application.command.RegisterCaseCommand;
import rw.mku.baggage.application.dto.CaseDetail;
import rw.mku.baggage.application.security.Session;
import rw.mku.baggage.domain.CaseStatus;
import rw.mku.baggage.domain.Permission;
import rw.mku.baggage.domain.Priority;
import rw.mku.baggage.domain.event.CaseEvent;
import rw.mku.baggage.domain.event.CaseEventPublisher;
import rw.mku.baggage.domain.exception.EntityNotFoundException;
import rw.mku.baggage.domain.exception.ValidationException;
import rw.mku.baggage.domain.model.BagTag;
import rw.mku.baggage.domain.model.BaggageCase;
import rw.mku.baggage.domain.model.CaseReference;
import rw.mku.baggage.domain.model.ContactInfo;
import rw.mku.baggage.domain.model.DamageReport;
import rw.mku.baggage.domain.model.FlightSegment;
import rw.mku.baggage.domain.model.Passenger;
import rw.mku.baggage.domain.model.StorageLocation;
import rw.mku.baggage.domain.model.User;
import rw.mku.baggage.domain.policy.SearchPriorityPolicy;
import rw.mku.baggage.domain.repository.BaggageCaseRepository;
import rw.mku.baggage.domain.repository.CaseQuery;
import rw.mku.baggage.domain.repository.CustodyTransferRepository;
import rw.mku.baggage.domain.repository.DeliveryTaskRepository;
import rw.mku.baggage.domain.repository.PassengerRepository;
import rw.mku.baggage.domain.repository.ReleaseRecordRepository;
import rw.mku.baggage.domain.repository.ScanEventRepository;
import rw.mku.baggage.domain.repository.StorageLocationRepository;
import rw.mku.baggage.domain.repository.UserRepository;
import rw.mku.baggage.infrastructure.persistence.Database;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.logging.Logger;

/**
 * Case registration and the read side of the workflow.
 *
 * <p>Where the transaction boundary sits is the important decision here. Registration builds
 * every value object <em>before</em> opening a transaction, so a malformed tag or an invalid
 * contact fails without touching the database at all; the transaction then covers the sequence
 * number, the passenger row, the case row, the retro-matching of earlier scans and the audit
 * entry as one unit. Either all of that is durable or none of it is.</p>
 *
 * <p>Domain events are published after the transaction commits, so a listener can never notify a
 * passenger about a case that was rolled back.</p>
 */
public final class CaseService {

    private static final Logger LOG = Logger.getLogger(CaseService.class.getName());

    private final Database database;
    private final BaggageCaseRepository cases;
    private final PassengerRepository passengers;
    private final ScanEventRepository scans;
    private final CustodyTransferRepository custody;
    private final ReleaseRecordRepository releases;
    private final DeliveryTaskRepository deliveries;
    private final StorageLocationRepository locations;
    private final UserRepository users;
    private final SearchPriorityPolicy priorityPolicy;
    private final CaseEventPublisher events;
    private final AuditTrail audit;
    private final String stationCode;

    public CaseService(Database database,
                       BaggageCaseRepository cases,
                       PassengerRepository passengers,
                       ScanEventRepository scans,
                       CustodyTransferRepository custody,
                       ReleaseRecordRepository releases,
                       DeliveryTaskRepository deliveries,
                       StorageLocationRepository locations,
                       UserRepository users,
                       SearchPriorityPolicy priorityPolicy,
                       CaseEventPublisher events,
                       AuditTrail audit,
                       String stationCode) {
        this.database = database;
        this.cases = cases;
        this.passengers = passengers;
        this.scans = scans;
        this.custody = custody;
        this.releases = releases;
        this.deliveries = deliveries;
        this.locations = locations;
        this.users = users;
        this.priorityPolicy = priorityPolicy;
        this.events = events;
        this.audit = audit;
        this.stationCode = stationCode;
    }

    // ------------------------------------------------------------------ registration

    /**
     * Registers a new case.
     *
     * @throws ValidationException when any supplied value fails a domain invariant, or when the
     *                             bag already has an open case
     */
    public BaggageCase register(Session actor, RegisterCaseCommand command) {
        actor.require(Permission.CASE_CREATE);
        Instant now = Instant.now();

        // Build and validate everything first: nothing below touches the database.
        BagTag tag = BagTag.of(command.bagTag());
        ContactInfo contact = new ContactInfo(command.email(), command.phone(), command.deliveryAddress());
        Passenger passenger = Passenger.newPassenger(command.passengerName(),
                command.recordLocator(), contact, command.documentSuffix());
        FlightSegment flight = new FlightSegment(command.carrierCode(), command.flightNumber(),
                command.originAirport(), command.destinationAirport(),
                command.scheduledArrival(), command.connectionDeparture());

        DamageReport damage = null;
        if (command.mishandlingType().requiresEvidence() || command.damageNotes() != null) {
            if (command.damageNotes() == null || command.damageNotes().isBlank()) {
                throw ValidationException.of("damageNotes",
                        "is required for %s cases".formatted(command.mishandlingType().label()));
            }
            damage = new DamageReport(command.damageNotes(), command.photoHashes(), now);
        }

        BaggageCase registered = database.inTransaction(connection -> {
            cases.findOpenByBagTag(tag).ifPresent(existing -> {
                throw new ValidationException(
                        "Bag tag %s already has an open case (%s)".formatted(tag, existing.reference()));
            });

            long sequence = cases.nextCaseSequence(stationCode, LocalDate.now(ZoneOffset.UTC));
            CaseReference reference = CaseReference.generate(stationCode,
                    LocalDate.now(ZoneOffset.UTC), sequence);

            Passenger storedPassenger = passengers.findByRecordLocator(passenger.recordLocator())
                    .map(existing -> passengers.save(existing.withContact(contact)))
                    .orElseGet(() -> passengers.save(passenger));

            BaggageCase draft = BaggageCase.register(reference, tag, storedPassenger, flight,
                    command.mishandlingType(), Priority.STANDARD, command.description(),
                    damageOrNull(command, now), actor.username(), now);

            // The policy decides the real priority; an agent may only raise it, never lower it.
            Priority computed = priorityPolicy.prioritise(draft, now);
            Priority effective = command.requestedPriority() != null
                    && command.requestedPriority().isAtLeast(computed)
                    ? command.requestedPriority()
                    : computed;

            BaggageCase saved = cases.save(draft.withPriority(effective));

            // Scans of this tag that arrived before the desk registered it now belong to the case.
            int retroMatched = scans.attachUnmatchedToCase(tag, reference);

            audit.recordSuccess(actor.userId(), actor.username(), "CASE_REGISTERED",
                    "CASE", reference.value(),
                    "tag=%s type=%s priority=%s retroMatchedScans=%d"
                            .formatted(tag, command.mishandlingType(), effective, retroMatched));
            return saved;
        });

        LOG.info(() -> "Registered case " + registered.reference() + " for tag " + tag);
        events.publish(new CaseEvent.CaseRegistered(registered, actor.username(), now));
        return registered;
    }

    private static DamageReport damageOrNull(RegisterCaseCommand command, Instant now) {
        if (command.damageNotes() == null || command.damageNotes().isBlank()) {
            return null;
        }
        return new DamageReport(command.damageNotes(), command.photoHashes(), now);
    }

    // ------------------------------------------------------------------ reads

    public Optional<BaggageCase> findByReference(Session actor, String reference) {
        actor.require(Permission.CASE_VIEW);
        CaseReference parsed = CaseReference.of(reference);
        return database.readOnly(c -> cases.findByReference(parsed));
    }

    public BaggageCase requireByReference(Session actor, String reference) {
        return findByReference(actor, reference)
                .orElseThrow(() -> new EntityNotFoundException("Case", reference));
    }

    public List<BaggageCase> search(Session actor, CaseQuery query) {
        actor.require(Permission.CASE_VIEW);
        return database.readOnly(c -> cases.search(query));
    }

    public long countMatching(Session actor, CaseQuery query) {
        actor.require(Permission.CASE_VIEW);
        return database.readOnly(c -> cases.countMatching(query));
    }

    /** Composed case view: case, scan trail, custody chain, receipt and delivery in one read. */
    public CaseDetail detail(Session actor, String reference) {
        actor.require(Permission.CASE_VIEW);
        CaseReference parsed = CaseReference.of(reference);

        return database.readOnly(connection -> {
            BaggageCase baggageCase = cases.findByReference(parsed)
                    .orElseThrow(() -> new EntityNotFoundException("Case", reference));
            var scanTrail = scans.findByCase(parsed);
            var chain = custody.findByCase(parsed);
            var receipt = releases.findByCase(parsed).orElse(null);
            var delivery = deliveries.findByCase(parsed).orElse(null);

            Set<Long> userIds = new HashSet<>();
            baggageCase.custodian().ifPresent(userIds::add);
            chain.forEach(link -> {
                userIds.add(link.toCustodian());
                link.handedOverBy().ifPresent(userIds::add);
            });
            scanTrail.forEach(scan -> scan.operator().ifPresent(userIds::add));
            if (receipt != null) {
                userIds.add(receipt.releasedBy());
                receipt.supervisor().ifPresent(userIds::add);
            }
            if (delivery != null) {
                delivery.courier().ifPresent(userIds::add);
            }

            Map<Long, String> names = new HashMap<>();
            for (Long id : userIds) {
                users.findById(id).map(User::fullName).ifPresent(name -> names.put(id, name));
            }
            return new CaseDetail(baggageCase, scanTrail, chain, receipt, delivery, names);
        });
    }

    public List<StorageLocation> listLocations() {
        return database.readOnly(c -> locations.findAll());
    }

    // ------------------------------------------------------------------ workflow

    /** REPORTED to SEARCHING. */
    public BaggageCase beginSearch(Session actor, String reference) {
        actor.require(Permission.CASE_UPDATE);
        return applyTransition(actor, reference, "SEARCH_STARTED", BaggageCase::beginSearch);
    }

    /** Closes a case, e.g. as a write-off after the tracing window expires. */
    public BaggageCase close(Session actor, String reference, String reason) {
        actor.require(Permission.CASE_CLOSE);
        if (reason == null || reason.isBlank()) {
            throw ValidationException.of("reason", "is required when closing a case");
        }
        return applyTransition(actor, reference, "CASE_CLOSED",
                current -> current.close(Instant.now()), reason);
    }

    /** Raises or lowers priority explicitly, e.g. after a passenger escalation. */
    public BaggageCase changePriority(Session actor, String reference, Priority priority) {
        actor.require(Permission.CASE_UPDATE);
        CaseReference parsed = CaseReference.of(reference);
        BaggageCase updated = database.inTransaction(connection -> {
            BaggageCase current = cases.findByReference(parsed)
                    .orElseThrow(() -> new EntityNotFoundException("Case", reference));
            BaggageCase changed = cases.save(current.withPriority(priority));
            audit.recordSuccess(actor.userId(), actor.username(), "PRIORITY_CHANGED",
                    "CASE", reference, "%s -> %s".formatted(current.priority(), priority));
            return changed;
        });
        LOG.fine(() -> "Priority of " + reference + " set to " + priority);
        return updated;
    }

    /** Re-applies the configured search-priority policy, used by the ageing sweep. */
    public Optional<BaggageCase> reapplyPriorityPolicy(Session actor, String reference) {
        actor.require(Permission.CASE_UPDATE);
        CaseReference parsed = CaseReference.of(reference);
        Instant now = Instant.now();

        return database.inTransaction(connection -> {
            BaggageCase current = cases.findByReference(parsed)
                    .orElseThrow(() -> new EntityNotFoundException("Case", reference));
            Priority computed = priorityPolicy.prioritise(current, now);
            if (computed == current.priority()) {
                return Optional.empty();
            }
            BaggageCase changed = cases.save(current.withPriority(computed));
            audit.recordSystem("PRIORITY_RECOMPUTED", "CASE", reference,
                    "%s -> %s by %s".formatted(current.priority(), computed, priorityPolicy.name()));
            return Optional.of(changed);
        });
    }

    /** Corrects passenger contact details; the audit row records that a correction happened. */
    public BaggageCase correctContact(Session actor, String reference, ContactInfo contact) {
        actor.require(Permission.CASE_UPDATE);
        CaseReference parsed = CaseReference.of(reference);
        return database.inTransaction(connection -> {
            BaggageCase current = cases.findByReference(parsed)
                    .orElseThrow(() -> new EntityNotFoundException("Case", reference));
            Passenger updated = current.passenger().withContact(contact);
            passengers.save(updated);
            audit.recordSuccess(actor.userId(), actor.username(), "CONTACT_CORRECTED",
                    "CASE", reference, "passenger=" + updated.initials());
            return current.withPassenger(updated);
        });
    }

    private BaggageCase applyTransition(Session actor, String reference, String action,
                                        java.util.function.UnaryOperator<BaggageCase> transition) {
        return applyTransition(actor, reference, action, transition, null);
    }

    private BaggageCase applyTransition(Session actor, String reference, String action,
                                        java.util.function.UnaryOperator<BaggageCase> transition,
                                        String detail) {
        CaseReference parsed = CaseReference.of(reference);
        Instant now = Instant.now();

        Transition result = database.inTransaction(connection -> {
            BaggageCase current = cases.findByReferenceForUpdate(parsed)
                    .orElseThrow(() -> new EntityNotFoundException("Case", reference));
            CaseStatus from = current.status();
            // The state machine is checked here, before any write happens.
            BaggageCase moved = transition.apply(current);
            BaggageCase saved = cases.save(moved);
            audit.recordSuccess(actor.userId(), actor.username(), action, "CASE", reference,
                    detail == null ? "%s -> %s".formatted(from, moved.status())
                            : "%s -> %s: %s".formatted(from, moved.status(), detail));
            return new Transition(saved, from);
        });

        events.publish(new CaseEvent.CaseStatusChanged(result.baggageCase(), result.from(),
                result.baggageCase().status(), actor.username(), now));
        return result.baggageCase();
    }

    private record Transition(BaggageCase baggageCase, CaseStatus from) {
    }
}
