package rw.mku.baggage.application.dto;

import rw.mku.baggage.domain.CaseStatus;
import rw.mku.baggage.domain.MishandlingType;
import rw.mku.baggage.domain.Priority;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Aggregated recovery performance for a reporting window.
 *
 * <p>Averages are {@link Optional} rather than zero. "No bag was recovered in this window" and
 * "recovery took no time at all" are completely different facts, and a dashboard that renders
 * {@code 0h} for an empty period reports a perfect score for having done nothing.</p>
 *
 * <p>The window is half-open, {@code [from, to)}. Every boundary in the system uses the same
 * convention so a case reported exactly at midnight is counted once, in one day, and adjacent
 * daily reports sum to the weekly one.</p>
 *
 * @param from                window start, inclusive
 * @param to                  window end, exclusive
 * @param totalCases          cases reported in the window
 * @param openCases           of those, still open now
 * @param releasedCases       of those, released
 * @param byStatus            counts per lifecycle state
 * @param byPriority          counts per priority
 * @param byType              counts per mishandling type
 * @param byCarrier           counts per operating carrier, highest first
 * @param averageRecovery     mean report-to-release duration, absent when nothing was released
 * @param medianRecovery      median report-to-release duration, absent when nothing was released
 * @param fastestRecovery     shortest report-to-release duration
 * @param slowestRecovery     longest report-to-release duration
 * @param ageingBands         open-case counts per ageing band, in band order
 * @param overdueCases        open cases past the service target for their priority
 * @param exceptionalReleases releases that needed a supervisor signature
 * @param custodyTransfers    custody links recorded in the window
 * @param scansRecorded       scans accepted in the window
 */
public record RecoveryStatistics(Instant from,
                                Instant to,
                                long totalCases,
                                long openCases,
                                long releasedCases,
                                Map<CaseStatus, Long> byStatus,
                                Map<Priority, Long> byPriority,
                                Map<MishandlingType, Long> byType,
                                Map<String, Long> byCarrier,
                                Duration averageRecovery,
                                Duration medianRecovery,
                                Duration fastestRecovery,
                                Duration slowestRecovery,
                                List<AgeingBand> ageingBands,
                                long overdueCases,
                                long exceptionalReleases,
                                long custodyTransfers,
                                long scansRecorded) {

    /**
     * One ageing bucket.
     *
     * @param label       display label such as {@code 24-48h}
     * @param upperBound  exclusive upper bound, null for the final open-ended band
     * @param openCases   open cases whose age falls in this band
     */
    public record AgeingBand(String label, Duration upperBound, long openCases) {

        public boolean isFinalBand() {
            return upperBound == null;
        }
    }

    public RecoveryStatistics {
        byStatus = Map.copyOf(byStatus);
        byPriority = Map.copyOf(byPriority);
        byType = Map.copyOf(byType);
        byCarrier = Map.copyOf(byCarrier);
        ageingBands = List.copyOf(ageingBands);
    }

    /** An empty result for a window with no cases; every average is genuinely absent. */
    public static RecoveryStatistics empty(Instant from, Instant to, List<AgeingBand> bands) {
        return new RecoveryStatistics(from, to, 0, 0, 0,
                Map.of(), Map.of(), Map.of(), Map.of(),
                null, null, null, null, bands, 0, 0, 0, 0);
    }

    public Optional<Duration> average() {
        return Optional.ofNullable(averageRecovery);
    }

    public Optional<Duration> median() {
        return Optional.ofNullable(medianRecovery);
    }

    public Optional<Duration> fastest() {
        return Optional.ofNullable(fastestRecovery);
    }

    public Optional<Duration> slowest() {
        return Optional.ofNullable(slowestRecovery);
    }

    /** Share of window cases that reached the passenger, absent when the window is empty. */
    public Optional<Double> releaseRate() {
        return totalCases == 0 ? Optional.empty()
                : Optional.of((double) releasedCases / totalCases);
    }

    public long count(CaseStatus status) {
        return byStatus.getOrDefault(status, 0L);
    }

    public long count(Priority priority) {
        return byPriority.getOrDefault(priority, 0L);
    }

    public long count(MishandlingType type) {
        return byType.getOrDefault(type, 0L);
    }

    public boolean isEmpty() {
        return totalCases == 0;
    }

    /** Formats a duration as {@code 1d 4h 12m}, or a dash when absent. */
    public static String formatDuration(Optional<Duration> duration) {
        return duration.map(RecoveryStatistics::formatDuration).orElse("—");
    }

    public static String formatDuration(Duration duration) {
        if (duration == null) {
            return "—";
        }
        long days = duration.toDays();
        long hours = duration.toHoursPart();
        long minutes = duration.toMinutesPart();
        if (days > 0) {
            return "%dd %dh %dm".formatted(days, hours, minutes);
        }
        if (hours > 0) {
            return "%dh %dm".formatted(hours, minutes);
        }
        return "%dm".formatted(minutes);
    }
}
