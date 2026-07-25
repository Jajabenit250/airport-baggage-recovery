package rw.mku.baggage.domain.model;

import rw.mku.baggage.domain.exception.ValidationException;

import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * One immutable link in the chain of custody.
 *
 * <p>The chain is append-only: transfers are never updated or deleted, so replaying them in
 * {@code occurredAt} order reconstructs every custody decision ever made about a bag. The
 * "a bag has at most one current custodian" rule is enforced by the aggregate and the database
 * row lock, not by scanning this history.</p>
 *
 * @param id             surrogate key, null before persistence
 * @param caseReference  case whose custody moved
 * @param fromCustodian  handing custodian, null for the first acceptance into the chain
 * @param toCustodian    accepting custodian
 * @param locationCode   where the handover physically happened
 * @param deviceId       device that captured the handover
 * @param acknowledgement signature or PIN captured from the accepting party
 * @param note           free-text remark, e.g. observed damage at handover
 * @param occurredAt     device clock at handover
 * @param recordedAt     server clock at acceptance
 * @param requestId      idempotency key from the submitting client
 */
public record CustodyTransfer(Long id,
                              CaseReference caseReference,
                              Long fromCustodian,
                              Long toCustodian,
                              String locationCode,
                              String deviceId,
                              String acknowledgement,
                              String note,
                              Instant occurredAt,
                              Instant recordedAt,
                              String requestId) {

    private static final Pattern ACK = Pattern.compile("^[A-Za-z0-9 ._-]{4,64}$");

    public CustodyTransfer {
        var errors = new ValidationException.Collector();
        locationCode = locationCode == null ? null : locationCode.trim().toUpperCase(Locale.ROOT);
        deviceId = deviceId == null ? null : deviceId.trim().toUpperCase(Locale.ROOT);
        acknowledgement = acknowledgement == null ? null : acknowledgement.trim();
        note = note == null ? null : note.trim();

        errors.check(caseReference != null, "caseReference", "is required");
        errors.check(toCustodian != null, "toCustodian", "is required");
        errors.check(fromCustodian == null || !fromCustodian.equals(toCustodian),
                "toCustodian", "must differ from the handing custodian");
        errors.check(locationCode != null && !locationCode.isBlank(), "locationCode", "is required");
        errors.check(deviceId != null && !deviceId.isBlank(), "deviceId", "is required");
        errors.check(acknowledgement != null && ACK.matcher(acknowledgement).matches(),
                "acknowledgement", "must be a 4-64 character signature or acceptance code");
        errors.check(note == null || note.length() <= 500, "note",
                "must be at most 500 characters");
        errors.check(occurredAt != null, "occurredAt", "is required");
        errors.check(recordedAt != null, "recordedAt", "is required");
        errors.check(requestId != null && !requestId.isBlank(), "requestId", "is required");
        errors.throwIfInvalid("Custody transfer");
    }

    public Optional<Long> handedOverBy() {
        return Optional.ofNullable(fromCustodian);
    }

    public Optional<String> remark() {
        return Optional.ofNullable(note);
    }

    /** True for the first link, where nobody handed the bag over because nobody held it. */
    public boolean isInitialAcceptance() {
        return fromCustodian == null;
    }

    public CustodyTransfer withId(long assignedId) {
        return new CustodyTransfer(assignedId, caseReference, fromCustodian, toCustodian,
                locationCode, deviceId, acknowledgement, note, occurredAt, recordedAt, requestId);
    }
}
