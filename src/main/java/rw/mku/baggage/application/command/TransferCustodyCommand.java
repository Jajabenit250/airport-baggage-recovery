package rw.mku.baggage.application.command;

import java.time.Instant;

/**
 * A request to take custody of a bag.
 *
 * <p>{@code expectedFromCustodian} is what makes concurrent transfers decidable. The client
 * states who it believes currently holds the bag — {@code null} meaning "nobody, this is the
 * first acceptance" — and the service compares that against the row it reads under a lock. A
 * mismatch means the world moved since the client last looked, and the request is refused with a
 * custody conflict instead of silently overwriting whatever happened in between.</p>
 *
 * <p>This is compare-and-set applied to a business fact. It is deliberately <em>not</em> the same
 * as the row version: a case can be edited (priority changed, contact corrected) without its
 * custody moving, and a handler accepting a bag should not be refused because an agent fixed a
 * phone number a moment earlier.</p>
 *
 * @param caseReference         case whose custody is moving
 * @param toCustodianId         accepting custodian
 * @param expectedFromCustodian who the client believes holds the bag now, null for unheld
 * @param locationCode          where the handover happens
 * @param deviceId              capturing device
 * @param acknowledgement       signature or acceptance code from the accepting party
 * @param note                  optional remark, e.g. damage noticed at handover
 * @param occurredAt            device clock at handover
 * @param requestId             client idempotency key
 */
public record TransferCustodyCommand(String caseReference,
                                     long toCustodianId,
                                     Long expectedFromCustodian,
                                     String locationCode,
                                     String deviceId,
                                     String acknowledgement,
                                     String note,
                                     Instant occurredAt,
                                     String requestId) {

    /** First acceptance of a located bag: the client asserts nobody holds it yet. */
    public static TransferCustodyCommand firstAcceptance(String caseReference, long toCustodianId,
                                                         String locationCode, String deviceId,
                                                         String acknowledgement, String note,
                                                         Instant occurredAt, String requestId) {
        return new TransferCustodyCommand(caseReference, toCustodianId, null, locationCode,
                deviceId, acknowledgement, note, occurredAt, requestId);
    }

    public java.util.Optional<Long> expectedHolder() {
        return java.util.Optional.ofNullable(expectedFromCustodian);
    }
}
