package rw.mku.baggage.application;

import rw.mku.baggage.application.dto.RecoveryStatistics;
import rw.mku.baggage.application.security.Session;
import rw.mku.baggage.domain.CaseStatus;
import rw.mku.baggage.domain.MishandlingType;
import rw.mku.baggage.domain.Permission;
import rw.mku.baggage.domain.Priority;
import rw.mku.baggage.domain.model.AuditEvent;
import rw.mku.baggage.domain.model.BaggageCase;
import rw.mku.baggage.domain.model.CaseReference;
import rw.mku.baggage.domain.model.CustodyTransfer;
import rw.mku.baggage.domain.model.ReleaseRecord;
import rw.mku.baggage.domain.model.User;
import rw.mku.baggage.domain.policy.SearchPriorityPolicy;
import rw.mku.baggage.domain.repository.AuditEventRepository;
import rw.mku.baggage.domain.repository.BaggageCaseRepository;
import rw.mku.baggage.domain.repository.CaseQuery;
import rw.mku.baggage.domain.repository.CustodyTransferRepository;
import rw.mku.baggage.domain.repository.ReleaseRecordRepository;
import rw.mku.baggage.domain.repository.ScanEventRepository;
import rw.mku.baggage.domain.repository.UserRepository;
import rw.mku.baggage.infrastructure.export.CsvWriter;
import rw.mku.baggage.infrastructure.persistence.Database;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.logging.Logger;
import java.util.stream.Collectors;

/**
 * Read-only reporting, grouping and CSV export.
 *
 * <p>Aggregation is done in Java with streams and collectors rather than in SQL. The trade-off is
 * deliberate: the windows here are a shift or a day (hundreds of cases, not millions), and doing
 * it in Java keeps the ageing bands, the service targets and the queue ordering defined exactly
 * once — in {@link Priority} and {@link SearchPriorityPolicy} — instead of being restated in SQL
 * where they could drift out of step with the domain. Row counts are bounded by
 * {@link CaseQuery#MAX_LIMIT} on every path, so the memory cost is capped.</p>
 *
 * <p>Empty windows and boundary dates are handled explicitly: the window is half-open
 * {@code [from, to)}, and every average is absent rather than zero when nothing was released.</p>
 */
public final class ReportingService {

    private static final Logger LOG = Logger.getLogger(ReportingService.class.getName());

    /** A bag in custody that has not moved for this long is flagged as a custody exception. */
    private static final Duration CUSTODY_STALE_AFTER = Duration.ofHours(12);

    private final Database database;
    private final BaggageCaseRepository cases;
    private final CustodyTransferRepository custody;
    private final ScanEventRepository scans;
    private final ReleaseRecordRepository releases;
    private final AuditEventRepository auditEvents;
    private final UserRepository users;
    private final List<Duration> ageingBandBounds;
    private final Path exportDirectory;

    public ReportingService(Database database,
                            BaggageCaseRepository cases,
                            CustodyTransferRepository custody,
                            ScanEventRepository scans,
                            ReleaseRecordRepository releases,
                            AuditEventRepository auditEvents,
                            UserRepository users,
                            List<Duration> ageingBandBounds,
                            Path exportDirectory) {
        this.database = database;
        this.cases = cases;
        this.custody = custody;
        this.scans = scans;
        this.releases = releases;
        this.auditEvents = auditEvents;
        this.users = users;
        this.ageingBandBounds = List.copyOf(ageingBandBounds);
        this.exportDirectory = exportDirectory;
    }

    // ------------------------------------------------------------------ statistics

    /**
     * Aggregates recovery performance for the half-open window {@code [from, to)}.
     *
     * @throws IllegalArgumentException when the window is inverted
     */
    public RecoveryStatistics statistics(Session actor, Instant from, Instant to) {
        actor.require(Permission.REPORT_VIEW);
        if (from == null || to == null) {
            throw new IllegalArgumentException("Both window bounds are required");
        }
        if (to.isBefore(from)) {
            throw new IllegalArgumentException("Report window end is before its start");
        }
        Instant now = Instant.now();

        return database.readOnly(connection -> {
            List<BaggageCase> window = cases.search(CaseQuery.builder()
                    .reportedBetween(from, to)
                    .limit(CaseQuery.MAX_LIMIT)
                    .build());

            if (window.isEmpty()) {
                // An empty window is a valid answer, not an error, and must not report zeros
                // for averages that have no data behind them.
                return RecoveryStatistics.empty(from, to, emptyBands());
            }

            Map<CaseStatus, Long> byStatus = window.stream().collect(Collectors.groupingBy(
                    BaggageCase::status, () -> new EnumMap<>(CaseStatus.class), Collectors.counting()));
            Map<Priority, Long> byPriority = window.stream().collect(Collectors.groupingBy(
                    BaggageCase::priority, () -> new EnumMap<>(Priority.class), Collectors.counting()));
            Map<MishandlingType, Long> byType = window.stream().collect(Collectors.groupingBy(
                    BaggageCase::mishandlingType, () -> new EnumMap<>(MishandlingType.class),
                    Collectors.counting()));

            // Carriers are open-ended, so sort by count descending and keep insertion order.
            Map<String, Long> byCarrier = window.stream()
                    .collect(Collectors.groupingBy(c -> c.flight().carrierCode(), Collectors.counting()))
                    .entrySet().stream()
                    .sorted(Map.Entry.<String, Long>comparingByValue().reversed()
                            .thenComparing(Map.Entry.comparingByKey()))
                    .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue,
                            (a, b) -> a, LinkedHashMap::new));

            List<Duration> recoveryTimes = window.stream()
                    .map(BaggageCase::recoveryTime)
                    .flatMap(Optional::stream)
                    .sorted()
                    .toList();

            long openCases = window.stream().filter(BaggageCase::isOpen).count();
            long released = window.stream()
                    .filter(c -> c.status() == CaseStatus.RELEASED || c.releasedAt() != null)
                    .count();
            long overdue = window.stream().filter(c -> c.isOverdue(now)).count();

            List<RecoveryStatistics.AgeingBand> bands = ageingBands(window, now);

            long exceptional = releases.findExceptionalBetween(from, to).size();
            long transfers = custody.findBetween(from, to).size();
            long scanCount = scans.findBetween(from, to).size();

            return new RecoveryStatistics(from, to, window.size(), openCases, released,
                    byStatus, byPriority, byType, byCarrier,
                    mean(recoveryTimes), median(recoveryTimes),
                    recoveryTimes.isEmpty() ? null : recoveryTimes.get(0),
                    recoveryTimes.isEmpty() ? null : recoveryTimes.get(recoveryTimes.size() - 1),
                    bands, overdue, exceptional, transfers, scanCount);
        });
    }

    /** Groups still-open cases into ageing bands using the configured hour boundaries. */
    private List<RecoveryStatistics.AgeingBand> ageingBands(List<BaggageCase> window, Instant now) {
        List<Duration> ages = window.stream()
                .filter(BaggageCase::isOpen)
                .map(c -> c.age(now))
                .toList();

        List<RecoveryStatistics.AgeingBand> bands = new ArrayList<>();
        Duration lower = Duration.ZERO;
        for (Duration upper : ageingBandBounds) {
            final Duration from = lower;
            long count = ages.stream()
                    .filter(age -> age.compareTo(from) >= 0 && age.compareTo(upper) < 0)
                    .count();
            bands.add(new RecoveryStatistics.AgeingBand(label(from, upper), upper, count));
            lower = upper;
        }
        final Duration last = lower;
        long beyond = ages.stream().filter(age -> age.compareTo(last) >= 0).count();
        bands.add(new RecoveryStatistics.AgeingBand(
                "%dh+".formatted(last.toHours()), null, beyond));
        return bands;
    }

    private List<RecoveryStatistics.AgeingBand> emptyBands() {
        return ageingBands(List.of(), Instant.now());
    }

    private static String label(Duration from, Duration to) {
        return from.isZero()
                ? "0-%dh".formatted(to.toHours())
                : "%d-%dh".formatted(from.toHours(), to.toHours());
    }

    /** Mean of a duration list, absent for an empty list rather than zero. */
    static Duration mean(List<Duration> durations) {
        if (durations.isEmpty()) {
            return null;
        }
        // Summed in seconds to avoid overflow that multiplying nanos across many rows can cause.
        long totalSeconds = durations.stream().mapToLong(Duration::getSeconds).sum();
        return Duration.ofSeconds(totalSeconds / durations.size());
    }

    /** Median of a pre-sorted duration list, absent for an empty list. */
    static Duration median(List<Duration> sorted) {
        if (sorted.isEmpty()) {
            return null;
        }
        int middle = sorted.size() / 2;
        if (sorted.size() % 2 == 1) {
            return sorted.get(middle);
        }
        return sorted.get(middle - 1).plus(sorted.get(middle)).dividedBy(2);
    }

    // ------------------------------------------------------------------ operational views

    /** Open cases in the order the search team should work them. */
    public List<BaggageCase> openWorkload(Session actor) {
        actor.require(Permission.CASE_VIEW);
        return database.readOnly(c -> cases.search(CaseQuery.openCases()))
                .stream()
                .sorted(SearchPriorityPolicy.queueOrder())
                .toList();
    }

    /** Open cases past the service target for their priority. */
    public List<BaggageCase> overdueSearches(Session actor) {
        actor.require(Permission.REPORT_VIEW);
        return database.readOnly(c -> cases.search(CaseQuery.builder()
                        .overdueOnly(true)
                        .limit(CaseQuery.MAX_LIMIT)
                        .build()))
                .stream()
                .sorted(SearchPriorityPolicy.queueOrder())
                .toList();
    }

    /**
     * Custody exceptions worth a supervisor's attention.
     *
     * <p>Two distinct problems, both indistinguishable from "fine" on a status list: a bag held by
     * someone for hours with no movement, and a located bag that nobody ever signed for.</p>
     */
    public List<CustodyException> custodyExceptions(Session actor) {
        actor.require(Permission.REPORT_VIEW);
        Instant now = Instant.now();

        return database.readOnly(connection -> {
            List<BaggageCase> open = cases.search(CaseQuery.openCases());
            List<CustodyException> exceptions = new ArrayList<>();

            for (BaggageCase baggageCase : open) {
                Optional<CustodyTransfer> latest = custody.findLatestForCase(baggageCase.reference());

                if (baggageCase.status() == CaseStatus.LOCATED && latest.isEmpty()) {
                    exceptions.add(new CustodyException(baggageCase, null,
                            "Located but never signed for",
                            baggageCase.located().map(at -> Duration.between(at, now))
                                    .orElse(Duration.ZERO)));
                    continue;
                }
                if (baggageCase.status().holdsPhysicalBag() && latest.isPresent()) {
                    Duration held = Duration.between(latest.get().occurredAt(), now);
                    if (held.compareTo(CUSTODY_STALE_AFTER) > 0) {
                        String holder = users.findById(latest.get().toCustodian())
                                .map(User::fullName).orElse("user #" + latest.get().toCustodian());
                        exceptions.add(new CustodyException(baggageCase, holder,
                                "No custody movement for %s".formatted(
                                        RecoveryStatistics.formatDuration(held)), held));
                    }
                }
            }
            exceptions.sort(Comparator.comparing(CustodyException::duration).reversed());
            return List.copyOf(exceptions);
        });
    }

    /**
     * A custody situation needing attention.
     *
     * @param baggageCase the affected case
     * @param holderName  current holder's name, null when nobody holds the bag
     * @param reason      why it is flagged
     * @param duration    how long the situation has persisted, used for ordering
     */
    public record CustodyException(BaggageCase baggageCase, String holderName,
                                   String reason, Duration duration) {

        public Optional<String> holder() {
            return Optional.ofNullable(holderName);
        }
    }

    public List<AuditEvent> recentAudit(Session actor, int limit) {
        actor.require(Permission.AUDIT_VIEW);
        return database.readOnly(c -> auditEvents.findRecent(limit));
    }

    public List<ReleaseRecord> exceptionalReleases(Session actor, Instant from, Instant to) {
        actor.require(Permission.AUDIT_VIEW);
        return database.readOnly(c -> releases.findExceptionalBetween(from, to));
    }

    // ------------------------------------------------------------------ CSV export

    /**
     * Case export for a window. Requires {@link Permission#REPORT_EXPORT}, which agents and
     * handlers do not hold — a bulk export of passenger data is a supervisor action.
     */
    public String exportCasesCsv(Session actor, Instant from, Instant to) {
        actor.require(Permission.REPORT_EXPORT);
        List<BaggageCase> window = database.readOnly(c -> cases.search(CaseQuery.builder()
                .reportedBetween(from, to)
                .limit(CaseQuery.MAX_LIMIT)
                .build()));

        CsvWriter csv = new CsvWriter().header(
                "case_reference", "bag_tag", "passenger", "record_locator", "carrier", "flight",
                "route", "mishandling_type", "status", "priority", "reported_at", "located_at",
                "released_at", "recovery_minutes", "age_minutes", "overdue", "opened_by");

        Instant now = Instant.now();
        for (BaggageCase c : window) {
            csv.row(c.reference().value(),
                    c.bagTag().value(),
                    // Initials only: a bulk export does not need full passenger names.
                    c.passenger().initials(),
                    c.passenger().recordLocator(),
                    c.flight().carrierCode(),
                    c.flight().designator(),
                    c.flight().route(),
                    c.mishandlingType(),
                    c.status(),
                    c.priority(),
                    c.reportedAt(),
                    c.locatedAt(),
                    c.releasedAt(),
                    c.recoveryTime().map(Duration::toMinutes).orElse(null),
                    c.age(now).toMinutes(),
                    c.isOverdue(now),
                    c.openedBy());
        }
        LOG.info(() -> "%s exported %d cases".formatted(actor.username(), window.size()));
        return csv.toCsv();
    }

    /** Chain-of-custody export for one case: the artefact handed over in a dispute. */
    public String exportCustodyChainCsv(Session actor, String reference) {
        actor.require(Permission.REPORT_EXPORT);
        CaseReference parsed = CaseReference.of(reference);

        return database.readOnly(connection -> {
            List<CustodyTransfer> chain = custody.findByCase(parsed);
            CsvWriter csv = new CsvWriter().header(
                    "case_reference", "sequence", "from_custodian", "to_custodian", "location",
                    "device", "acknowledgement", "note", "occurred_at", "recorded_at", "request_id");

            int sequence = 1;
            for (CustodyTransfer link : chain) {
                csv.row(link.caseReference().value(),
                        sequence++,
                        link.handedOverBy().map(this::userName).orElse("(initial acceptance)"),
                        userName(link.toCustodian()),
                        link.locationCode(),
                        link.deviceId(),
                        link.acknowledgement(),
                        link.remark().orElse(""),
                        link.occurredAt(),
                        link.recordedAt(),
                        link.requestId());
            }
            return csv.toCsv();
        });
    }

    /** Audit export, the compliance artefact for a reporting period. */
    public String exportAuditCsv(Session actor, Instant from, Instant to) {
        actor.require(Permission.AUDIT_VIEW);
        actor.require(Permission.REPORT_EXPORT);
        List<AuditEvent> window = database.readOnly(c -> auditEvents.findBetween(from, to, 5000));

        CsvWriter csv = new CsvWriter().header(
                "occurred_at", "actor", "action", "entity_type", "entity_id",
                "outcome", "detail", "correlation_id");
        for (AuditEvent event : window) {
            csv.row(event.occurredAt(), event.actorName(), event.action(), event.entityType(),
                    event.entityId(), event.outcome(), event.detail(),
                    event.correlation().orElse(""));
        }
        return csv.toCsv();
    }

    /** Statistics summary as CSV, one metric per row so it pastes straight into a report. */
    public String exportStatisticsCsv(Session actor, Instant from, Instant to) {
        actor.require(Permission.REPORT_EXPORT);
        RecoveryStatistics stats = statistics(actor, from, to);

        CsvWriter csv = new CsvWriter().header("metric", "value");
        csv.row("window_from", stats.from());
        csv.row("window_to", stats.to());
        csv.row("total_cases", stats.totalCases());
        csv.row("open_cases", stats.openCases());
        csv.row("released_cases", stats.releasedCases());
        csv.row("overdue_cases", stats.overdueCases());
        csv.row("exceptional_releases", stats.exceptionalReleases());
        csv.row("custody_transfers", stats.custodyTransfers());
        csv.row("scans_recorded", stats.scansRecorded());
        csv.row("average_recovery_minutes",
                stats.average().map(Duration::toMinutes).orElse(null));
        csv.row("median_recovery_minutes",
                stats.median().map(Duration::toMinutes).orElse(null));
        csv.row("release_rate", stats.releaseRate().orElse(null));
        stats.byStatus().forEach((status, count) -> csv.row("status_" + status, count));
        stats.byPriority().forEach((priority, count) -> csv.row("priority_" + priority, count));
        stats.byType().forEach((type, count) -> csv.row("type_" + type, count));
        stats.ageingBands().forEach(band -> csv.row("ageing_" + band.label(), band.openCases()));
        return csv.toCsv();
    }

    /**
     * Writes already-rendered CSV content to a timestamped file in the export directory.
     *
     * <p>Uses {@code CREATE_NEW}, so an export never overwrites an earlier one; the timestamped
     * name makes a collision essentially impossible, and a collision that does happen is
     * reported rather than silently destroying the previous file.</p>
     */
    public Path writeCsv(Session actor, String csvContent, String prefix) {
        actor.require(Permission.REPORT_EXPORT);
        Path target = CsvWriter.writeContent(exportDirectory,
                CsvWriter.timestampedName(prefix, Instant.now()), csvContent);
        LOG.info(() -> "%s wrote export %s".formatted(actor.username(), target));
        return target;
    }

    private String userName(long userId) {
        return users.findById(userId).map(User::fullName).orElse("user #" + userId);
    }

    public Path exportDirectory() {
        return exportDirectory;
    }
}
