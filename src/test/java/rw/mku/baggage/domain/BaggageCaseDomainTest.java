package rw.mku.baggage.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import rw.mku.baggage.domain.exception.IllegalCaseTransitionException;
import rw.mku.baggage.domain.exception.ValidationException;
import rw.mku.baggage.domain.model.BagTag;
import rw.mku.baggage.domain.model.BaggageCase;
import rw.mku.baggage.domain.model.CaseReference;
import rw.mku.baggage.domain.model.ContactInfo;
import rw.mku.baggage.domain.model.FlightSegment;
import rw.mku.baggage.domain.model.Passenger;

import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("Baggage Case Domain Model Invariants and State Machine Tests")
class BaggageCaseDomainTest {

    @Test
    @DisplayName("Validates BagTag 10-digit IATA format")
    void testBagTagValidation() {
        assertDoesNotThrow(() -> new BagTag("0731402118"));
        assertThrows(ValidationException.class, () -> new BagTag("12345")); // Too short
        assertThrows(ValidationException.class, () -> new BagTag("ABCDEFGHIJ")); // Non-numeric
    }

    @Test
    @DisplayName("Validates Passenger and ContactInfo invariants")
    void testPassengerValidation() {
        assertThrows(ValidationException.class, () ->
                Passenger.newPassenger("", "RW7K2M", new ContactInfo("invalid-email", null, null), "310"));
    }

    @Test
    @DisplayName("Enforces valid state machine lifecycle transitions")
    void testLifecycleTransitions() {
        Instant now = Instant.now();
        Passenger passenger = Passenger.newPassenger("Alice Mukamana", "RW7K2M",
                new ContactInfo("alice@example.com", "+250788112233", "Kigali"), "310");
        FlightSegment flight = new FlightSegment("RW", "412", "KGL", "DXB",
                now.minus(Duration.ofHours(2)), null);

        BaggageCase baggageCase = BaggageCase.register(
                CaseReference.of("KGL-2026-000001"),
                new BagTag("0731402118"),
                passenger,
                flight,
                MishandlingType.MISSING,
                Priority.STANDARD,
                "Black Samsonite suite case",
                null,
                "agent1",
                now);

        assertEquals(CaseStatus.REPORTED, baggageCase.status());

        // REPORTED -> SEARCHING
        BaggageCase searching = baggageCase.beginSearch();
        assertEquals(CaseStatus.SEARCHING, searching.status());

        // SEARCHING -> LOCATED
        BaggageCase located = searching.markLocated("STORE-A1", now);
        assertEquals(CaseStatus.LOCATED, located.status());

        // LOCATED -> IN_CUSTODY
        BaggageCase inCustody = located.acceptCustody(100L, "STORE-A1");
        assertEquals(CaseStatus.IN_CUSTODY, inCustody.status());

        // IN_CUSTODY -> READY_FOR_RELEASE
        BaggageCase ready = inCustody.markReadyForRelease();
        assertEquals(CaseStatus.READY_FOR_RELEASE, ready.status());

        // READY_FOR_RELEASE -> RELEASED
        BaggageCase released = ready.release(now);
        assertEquals(CaseStatus.RELEASED, released.status());

        // RELEASED -> CLOSED
        BaggageCase closed = released.close(now);
        assertEquals(CaseStatus.CLOSED, closed.status());
    }

    @Test
    @DisplayName("Illegal transition directly from REPORTED to RELEASED throws Domain Exception")
    void testIllegalTransitionThrows() {
        Instant now = Instant.now();
        Passenger passenger = Passenger.newPassenger("Alice Mukamana", "RW7K2M",
                new ContactInfo("alice@example.com", "+250788112233", "Kigali"), "310");
        FlightSegment flight = new FlightSegment("RW", "412", "KGL", "DXB",
                now.minus(Duration.ofHours(2)), null);

        BaggageCase baggageCase = BaggageCase.register(
                CaseReference.of("KGL-2026-000002"),
                new BagTag("0571998043"),
                passenger,
                flight,
                MishandlingType.MISSING,
                Priority.STANDARD,
                "Red duffel bag",
                null,
                "agent1",
                now);

        assertThrows(IllegalCaseTransitionException.class, () -> baggageCase.release(now));
    }
}
