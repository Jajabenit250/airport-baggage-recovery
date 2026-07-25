package rw.mku.baggage.domain.model;

import rw.mku.baggage.domain.ScanType;
import rw.mku.baggage.domain.exception.ValidationException;

import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * One tag read reported by a scanner device.
 *
 * <p>Two clocks are recorded on purpose. {@code occurredAt} is the device's own clock and may be
 * stale — a handheld that lost the network buffers reads and replays them later — while
 * {@code recordedAt} is the server clock at acceptance. Ordering the scan trail by
 * {@code occurredAt} is what makes out-of-order arrival harmless; keeping {@code recordedAt}
 * separate is what lets the audit show when the system actually learned of the read.</p>
 *
 * <p>{@code requestId} is the idempotency key. A scanner that retries after a dropped
 * acknowledgement sends the same id, and the server recognises the replay instead of writing a
 * second scan.</p>
 *
 * @param id            surrogate key, null before persistence
 * @param bagTag        licence plate that was read
 * @param scanType      what kind of read this was
 * @param locationCode  where the read happened
 * @param deviceId      scanner or vehicle terminal identifier
 * @param operatorId    user operating the device, null for fixed unattended readers
 * @param caseReference case the scan was matched to, null when the tag is not yet in a case
 * @param occurredAt    device clock at the moment of the read
 * @param recordedAt    server clock when the read was accepted
 * @param requestId     client-generated idempotency key
 */
public record ScanEvent(Long id,
                        BagTag bagTag,
                        ScanType scanType,
                        String locationCode,
                        String deviceId,
                        Long operatorId,
                        CaseReference caseReference,
                        Instant occurredAt,
                        Instant recordedAt,
                        String requestId) {

    private static final Pattern DEVICE = Pattern.compile("^[A-Z0-9][A-Z0-9._-]{2,31}$");
    private static final Pattern REQUEST_ID = Pattern.compile("^[A-Za-z0-9._:-]{8,64}$");

    /** A device clock further ahead than this is rejected rather than trusted. */
    public static final Duration MAX_CLOCK_SKEW = Duration.ofMinutes(5);

    public ScanEvent {
        var errors = new ValidationException.Collector();
        locationCode = locationCode == null ? null : locationCode.trim().toUpperCase(Locale.ROOT);
        deviceId = deviceId == null ? null : deviceId.trim().toUpperCase(Locale.ROOT);
        requestId = requestId == null ? null : requestId.trim();

        errors.check(bagTag != null, "bagTag", "is required");
        errors.check(scanType != null, "scanType", "is required");
        errors.check(locationCode != null && !locationCode.isBlank(), "locationCode", "is required");
        errors.check(deviceId != null && DEVICE.matcher(deviceId).matches(),
                "deviceId", "must be 3-32 upper-case characters, digits, dot, underscore or hyphen");
        errors.check(occurredAt != null, "occurredAt", "is required");
        errors.check(recordedAt != null, "recordedAt", "is required");
        errors.check(requestId != null && REQUEST_ID.matcher(requestId).matches(),
                "requestId", "must be an 8-64 character idempotency key");
        if (occurredAt != null && recordedAt != null) {
            errors.check(occurredAt.isBefore(recordedAt.plus(MAX_CLOCK_SKEW)),
                    "occurredAt", "is more than 5 minutes ahead of the server clock");
        }
        errors.throwIfInvalid("Scan event");
    }

    public Optional<Long> operator() {
        return Optional.ofNullable(operatorId);
    }

    public Optional<CaseReference> matchedCase() {
        return Optional.ofNullable(caseReference);
    }

    public boolean isMatched() {
        return caseReference != null;
    }

    /** How long the read sat on the device before the server saw it. */
    public Duration reportingLag() {
        Duration lag = Duration.between(occurredAt, recordedAt);
        return lag.isNegative() ? Duration.ZERO : lag;
    }

    /** True when the read was buffered offline and replayed later. */
    public boolean wasDelayed() {
        return reportingLag().compareTo(Duration.ofMinutes(1)) > 0;
    }

    public ScanEvent withId(long assignedId) {
        return new ScanEvent(assignedId, bagTag, scanType, locationCode, deviceId, operatorId,
                caseReference, occurredAt, recordedAt, requestId);
    }

    public ScanEvent matchedTo(CaseReference matched) {
        return new ScanEvent(id, bagTag, scanType, locationCode, deviceId, operatorId,
                matched, occurredAt, recordedAt, requestId);
    }
}
