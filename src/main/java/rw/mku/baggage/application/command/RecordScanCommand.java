package rw.mku.baggage.application.command;

import rw.mku.baggage.domain.ScanType;

import java.time.Instant;

/**
 * A tag read submitted by a scanner device.
 *
 * <p>{@code requestId} is supplied by the client and is the idempotency key: replaying the same
 * command after a lost acknowledgement returns the original result instead of writing a second
 * scan.</p>
 *
 * @param bagTag       licence plate that was read
 * @param scanType     kind of read
 * @param locationCode where the read happened
 * @param deviceId     scanner identity
 * @param operatorId   signed-in operator, null for an unattended reader
 * @param occurredAt   device clock at the read
 * @param requestId    client idempotency key
 */
public record RecordScanCommand(String bagTag,
                                ScanType scanType,
                                String locationCode,
                                String deviceId,
                                Long operatorId,
                                Instant occurredAt,
                                String requestId) {
}
