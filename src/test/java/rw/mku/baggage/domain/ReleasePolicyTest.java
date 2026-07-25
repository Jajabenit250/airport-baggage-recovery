package rw.mku.baggage.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import rw.mku.baggage.domain.model.BagTag;
import rw.mku.baggage.domain.model.BaggageCase;
import rw.mku.baggage.domain.model.CaseReference;
import rw.mku.baggage.domain.model.ContactInfo;
import rw.mku.baggage.domain.model.FlightSegment;
import rw.mku.baggage.domain.model.Passenger;
import rw.mku.baggage.domain.policy.ExceptionalReleaseVerificationPolicy;
import rw.mku.baggage.domain.policy.ReleaseDecision;
import rw.mku.baggage.domain.policy.ReleaseRequest;
import rw.mku.baggage.domain.policy.ReleaseVerificationPolicy;
import rw.mku.baggage.domain.policy.StandardReleaseVerificationPolicy;
import rw.mku.baggage.domain.policy.SupervisorApproval;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("Interchangeable Release Verification Policy Strategy Tests")
class ReleasePolicyTest {

    @Test
    @DisplayName("Standard release policy requires matching claim check and verified identity")
    void testStandardReleasePolicy() {
        BaggageCase baggageCase = createReadyCase();
        ReleaseVerificationPolicy policy = new StandardReleaseVerificationPolicy();

        // Matching claim check tag & identity confirmed -> Approved
        ReleaseRequest validRequest = new ReleaseRequest(
                baggageCase,
                "310",
                baggageCase.bagTag().value(),
                true,
                null,
                Instant.now());

        ReleaseDecision decision = policy.verify(validRequest);
        assertInstanceOf(ReleaseDecision.Approved.class, decision);

        // Mismatched claim check tag & document -> Requires Supervisor Approval
        ReleaseRequest invalidRequest = new ReleaseRequest(
                baggageCase,
                "999",
                "9999999999",
                false,
                null,
                Instant.now());

        ReleaseDecision escalation = policy.verify(invalidRequest);
        assertInstanceOf(ReleaseDecision.RequiresSupervisorApproval.class, escalation);
    }

    @Test
    @DisplayName("Exceptional release policy requires valid supervisor approval")
    void testExceptionalReleasePolicy() {
        BaggageCase baggageCase = createReadyCase();
        ReleaseVerificationPolicy policy = new ExceptionalReleaseVerificationPolicy();

        SupervisorApproval approval = new SupervisorApproval(
                10L,
                "Clarisse Uwase",
                "Lost claim check but passenger verified via seat assignment",
                Instant.now());

        ReleaseRequest exceptionalRequest = new ReleaseRequest(
                baggageCase,
                "310",
                null,
                true,
                approval,
                Instant.now());

        ReleaseDecision approved = policy.verify(exceptionalRequest);
        assertInstanceOf(ReleaseDecision.Approved.class, approved);

        // Missing supervisor approval -> Requires Supervisor Approval
        ReleaseRequest missingApproval = new ReleaseRequest(
                baggageCase,
                null,
                null,
                false,
                null,
                Instant.now());

        ReleaseDecision notApproved = policy.verify(missingApproval);
        assertInstanceOf(ReleaseDecision.RequiresSupervisorApproval.class, notApproved);
    }

    private BaggageCase createReadyCase() {
        Instant now = Instant.now();
        Passenger passenger = Passenger.newPassenger("Alice Mukamana", "RW7K2M",
                new ContactInfo("alice@example.com", "+250788112233", "Kigali"), "310");
        FlightSegment flight = new FlightSegment("RW", "412", "KGL", "DXB", now, null);

        return BaggageCase.register(
                CaseReference.of("KGL-2026-000003"),
                new BagTag("0731402118"),
                passenger,
                flight,
                MishandlingType.MISSING,
                Priority.STANDARD,
                "Blue hardcase",
                null,
                "agent1",
                now)
                .beginSearch()
                .markLocated("STORE-A1", now)
                .acceptCustody(100L, "STORE-A1")
                .markReadyForRelease();
    }
}
