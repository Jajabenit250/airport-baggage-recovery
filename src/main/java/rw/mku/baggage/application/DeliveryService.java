package rw.mku.baggage.application;

import rw.mku.baggage.application.command.ReleaseCaseCommand;
import rw.mku.baggage.application.security.Session;
import rw.mku.baggage.domain.CaseStatus;
import rw.mku.baggage.domain.DeliveryStatus;
import rw.mku.baggage.domain.Permission;
import rw.mku.baggage.domain.Role;
import rw.mku.baggage.domain.exception.EntityNotFoundException;
import rw.mku.baggage.domain.exception.ValidationException;
import rw.mku.baggage.domain.model.BaggageCase;
import rw.mku.baggage.domain.model.CaseReference;
import rw.mku.baggage.domain.model.DeliveryTask;
import rw.mku.baggage.domain.model.ReleaseRecord;
import rw.mku.baggage.domain.model.User;
import rw.mku.baggage.domain.policy.DeliveryRoutingPolicy;
import rw.mku.baggage.domain.repository.BaggageCaseRepository;
import rw.mku.baggage.domain.repository.DeliveryTaskRepository;
import rw.mku.baggage.domain.repository.UserRepository;
import rw.mku.baggage.infrastructure.persistence.Database;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.logging.Logger;

/**
 * Courier delivery workflow: raise a task, route it, track it, close it.
 *
 * <p>Completion delegates the actual release to {@link CustodyService} rather than reimplementing
 * it. A courier handover <em>is</em> a release, and having two code paths that both end a chain
 * of custody is how the two eventually disagree.</p>
 */
public final class DeliveryService {

    private static final Logger LOG = Logger.getLogger(DeliveryService.class.getName());

    /**
     * Same-district and cross-district road estimates in kilometres.
     *
     * <p>A production deployment would call the routing provider used for the courier app; the
     * estimate is deliberately isolated in {@link #estimateDistanceKm} so replacing it touches
     * one method and no policy.</p>
     */
    private static final double SAME_DISTRICT_KM = 6.0;
    private static final double CROSS_DISTRICT_KM = 24.0;

    private final Database database;
    private final DeliveryTaskRepository tasks;
    private final BaggageCaseRepository cases;
    private final UserRepository users;
    private final DeliveryRoutingPolicy routingPolicy;
    private final CustodyService custodyService;
    private final AuditTrail audit;
    private final Duration serviceLevel;

    public DeliveryService(Database database,
                           DeliveryTaskRepository tasks,
                           BaggageCaseRepository cases,
                           UserRepository users,
                           DeliveryRoutingPolicy routingPolicy,
                           CustodyService custodyService,
                           AuditTrail audit,
                           Duration serviceLevel) {
        this.database = database;
        this.tasks = tasks;
        this.cases = cases;
        this.users = users;
        this.routingPolicy = routingPolicy;
        this.custodyService = custodyService;
        this.audit = audit;
        this.serviceLevel = serviceLevel;
    }

    // ------------------------------------------------------------------ creation and routing

    /** Raises a delivery for a staged case whose passenger gave a delivery address. */
    public DeliveryTask raise(Session actor, String reference) {
        actor.require(Permission.DELIVERY_ASSIGN);
        CaseReference parsed = CaseReference.of(reference);
        Instant now = Instant.now();

        return database.inTransaction(connection -> {
            BaggageCase baggageCase = cases.findByReference(parsed)
                    .orElseThrow(() -> new EntityNotFoundException("Case", reference));

            if (baggageCase.status() != CaseStatus.READY_FOR_RELEASE) {
                throw new ValidationException(
                        "Case %s is %s; only a case ready for release can be couriered"
                                .formatted(reference, baggageCase.status()));
            }
            String address = baggageCase.passenger().contact().address()
                    .orElseThrow(() -> ValidationException.of("deliveryAddress",
                            "is not recorded for this passenger, so the bag must be collected"));

            tasks.findByCase(parsed).ifPresent(existing -> {
                throw new ValidationException("Case %s already has a delivery task (%s)"
                        .formatted(reference, existing.status()));
            });

            DeliveryTask created = tasks.save(DeliveryTask.raise(parsed, address, now, serviceLevel));
            audit.recordSuccess(actor.userId(), actor.username(), "DELIVERY_RAISED",
                    "DELIVERY", reference, "due=" + created.dueBy());
            return created;
        });
    }

    /**
     * Assigns a courier using the configured routing strategy.
     *
     * @return the assigned task, or empty when no courier can take it right now
     */
    public Optional<DeliveryTask> autoAssign(Session actor, long taskId) {
        actor.require(Permission.DELIVERY_ASSIGN);
        Instant now = Instant.now();

        return database.inTransaction(connection -> {
            DeliveryTask task = tasks.findById(taskId)
                    .orElseThrow(() -> new EntityNotFoundException("DeliveryTask", taskId));

            List<DeliveryRoutingPolicy.CourierCandidate> candidates = buildCandidates(task);
            Optional<DeliveryRoutingPolicy.CourierCandidate> chosen =
                    routingPolicy.choose(task, candidates, now);

            if (chosen.isEmpty()) {
                audit.recordSuccess(actor.userId(), actor.username(), "DELIVERY_UNASSIGNED",
                        "DELIVERY", task.caseReference().value(),
                        "no courier available among %d candidates".formatted(candidates.size()));
                return Optional.empty();
            }

            DeliveryTask assigned = tasks.save(task.assignTo(chosen.get().courierId(), now));
            audit.recordSuccess(actor.userId(), actor.username(), "DELIVERY_ASSIGNED",
                    "DELIVERY", task.caseReference().value(),
                    "courier=%s policy=%s distance=%.1fkm".formatted(
                            chosen.get().name(), routingPolicy.name(), chosen.get().distanceKm()));
            LOG.info(() -> "Delivery " + task.caseReference() + " assigned to " + chosen.get().name());
            return Optional.of(assigned);
        });
    }

    /** Assigns a named courier, for a dispatcher overriding the routing policy. */
    public DeliveryTask assignTo(Session actor, long taskId, long courierId) {
        actor.require(Permission.DELIVERY_ASSIGN);
        Instant now = Instant.now();

        return database.inTransaction(connection -> {
            DeliveryTask task = tasks.findById(taskId)
                    .orElseThrow(() -> new EntityNotFoundException("DeliveryTask", taskId));
            User courier = users.findById(courierId)
                    .orElseThrow(() -> new EntityNotFoundException("User", courierId));
            if (!courier.can(Permission.DELIVERY_COMPLETE)) {
                throw ValidationException.of("courierId",
                        "%s is not a courier".formatted(courier.username()));
            }
            DeliveryTask assigned = tasks.save(task.assignTo(courierId, now));
            audit.recordSuccess(actor.userId(), actor.username(), "DELIVERY_ASSIGNED",
                    "DELIVERY", task.caseReference().value(),
                    "courier=%s manual".formatted(courier.username()));
            return assigned;
        });
    }

    private List<DeliveryRoutingPolicy.CourierCandidate> buildCandidates(DeliveryTask task) {
        Map<Long, Integer> activeCounts = tasks.activeTaskCountByCourier();
        return users.findByRole(Role.COURIER).stream()
                .filter(User::active)
                .map(courier -> new DeliveryRoutingPolicy.CourierCandidate(
                        courier.id(),
                        courier.fullName(),
                        "LANDSIDE",
                        estimateDistanceKm(courier, task.address()),
                        activeCounts.getOrDefault(courier.id(), 0),
                        true))
                .toList();
    }

    /**
     * Rough road-distance estimate. Deterministic so routing decisions are reproducible in
     * tests; the district token of the address is compared with the courier's declared area,
     * which for the demonstration data is encoded in the courier's full name suffix.
     */
    static double estimateDistanceKm(User courier, String address) {
        String district = firstToken(address);
        boolean sameDistrict = courier.fullName().toUpperCase(Locale.ROOT).contains(district);
        return sameDistrict ? SAME_DISTRICT_KM : CROSS_DISTRICT_KM;
    }

    private static String firstToken(String address) {
        String[] parts = address.trim().toUpperCase(Locale.ROOT).split("[,\\s]+");
        return parts.length == 0 ? "" : parts[parts.length - 1];
    }

    // ------------------------------------------------------------------ progress

    public DeliveryTask startTransit(Session actor, long taskId) {
        actor.require(Permission.DELIVERY_COMPLETE);
        return database.inTransaction(connection -> {
            DeliveryTask task = requireOwnTask(actor, taskId);
            DeliveryTask moved = tasks.save(task.startTransit());
            audit.recordSuccess(actor.userId(), actor.username(), "DELIVERY_IN_TRANSIT",
                    "DELIVERY", task.caseReference().value(), null);
            return moved;
        });
    }

    /**
     * Completes a delivery: releases the case through {@link CustodyService}, then marks the task
     * delivered. Ordering matters — if the release is refused nothing is marked delivered, so the
     * task stays actionable rather than silently closing over a failed handover.
     */
    public ReleaseRecord complete(Session actor, long taskId, String presentedDocument,
                                  String presentedTagStub, String requestId) {
        actor.require(Permission.DELIVERY_COMPLETE);
        Instant now = Instant.now();

        DeliveryTask task = database.readOnly(c -> tasks.findById(taskId))
                .orElseThrow(() -> new EntityNotFoundException("DeliveryTask", taskId));
        if (!task.status().isActive()) {
            throw new ValidationException("Delivery %d is already %s".formatted(taskId, task.status()));
        }

        ReleaseRecord receipt = custodyService.release(actor, new ReleaseCaseCommand(
                task.caseReference().value(), presentedDocument, presentedTagStub,
                true, null, null, null, null, requestId));

        database.runInTransaction(connection -> {
            DeliveryTask current = tasks.findById(taskId).orElseThrow();
            DeliveryTask delivered = current.status() == DeliveryStatus.ASSIGNED
                    ? current.startTransit().complete(now)
                    : current.complete(now);
            tasks.save(delivered);
            audit.recordSuccess(actor.userId(), actor.username(), "DELIVERY_COMPLETED",
                    "DELIVERY", task.caseReference().value(), "receipt=" + receipt.receiptCode());
        });

        LOG.info(() -> "Delivery " + task.caseReference() + " completed by " + actor.username());
        return receipt;
    }

    public DeliveryTask fail(Session actor, long taskId, String reason) {
        actor.require(Permission.DELIVERY_COMPLETE);
        if (reason == null || reason.isBlank()) {
            throw ValidationException.of("reason", "is required when a delivery fails");
        }
        Instant now = Instant.now();
        return database.inTransaction(connection -> {
            DeliveryTask task = requireOwnTask(actor, taskId);
            DeliveryTask failed = tasks.save(task.fail(reason, now));
            audit.recordSuccess(actor.userId(), actor.username(), "DELIVERY_FAILED",
                    "DELIVERY", task.caseReference().value(), reason);
            return failed;
        });
    }

    /**
     * A courier may only act on their own task. Without this a courier could close a colleague's
     * delivery, which would put the wrong name on a chain-of-custody record.
     */
    private DeliveryTask requireOwnTask(Session actor, long taskId) {
        DeliveryTask task = tasks.findById(taskId)
                .orElseThrow(() -> new EntityNotFoundException("DeliveryTask", taskId));
        boolean ownTask = task.courier().filter(id -> id == actor.userId()).isPresent();
        if (!ownTask && !actor.can(Permission.DELIVERY_ASSIGN)) {
            throw ValidationException.of("taskId", "is assigned to another courier");
        }
        return task;
    }

    // ------------------------------------------------------------------ reads

    public List<DeliveryTask> pending(Session actor) {
        actor.require(Permission.CASE_VIEW);
        return database.readOnly(c -> tasks.findByStatus(DeliveryStatus.PENDING));
    }

    public List<DeliveryTask> forCourier(Session actor, long courierId) {
        actor.require(Permission.CASE_VIEW);
        return database.readOnly(c -> tasks.findByCourier(courierId));
    }

    public List<DeliveryTask> overdue(Session actor) {
        actor.require(Permission.REPORT_VIEW);
        return database.readOnly(c -> tasks.findOverdue(Instant.now()));
    }

    public List<DeliveryTask> all(Session actor) {
        actor.require(Permission.CASE_VIEW);
        return database.readOnly(c -> tasks.findAll());
    }
}
