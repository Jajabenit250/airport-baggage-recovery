package rw.mku.baggage.domain;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/**
 * Lifecycle of a baggage case.
 *
 * <p>The legal transition graph lives inside the enum rather than being scattered across
 * services: every layer that needs to know whether a move is legal asks the same object, so
 * the Swing desktop, the TCP server and the servlet dashboard can never disagree about the
 * rules. Illegal transitions are rejected before any database work begins, which is what keeps
 * {@code IllegalCaseTransitionException} from ever leaving a partial write behind.</p>
 */
public enum CaseStatus {

    /** Passenger has reported the bag missing, damaged or misrouted at a service desk. */
    REPORTED("Reported", "Case opened at a service desk, search not yet started"),

    /** Active tracing: tag broadcasts, terminal sweeps and world-tracer style matching. */
    SEARCHING("Searching", "Active tracing across terminals and storage zones"),

    /** A scan has physically matched the bag, but nobody has signed for it yet. */
    LOCATED("Located", "Bag matched by scan, awaiting custody acceptance"),

    /** A named custodian holds the bag; every movement from here is chain-of-custody tracked. */
    IN_CUSTODY("In custody", "Held by a named custodian in the chain of custody"),

    /** Verification passed (or a supervisor approved an exception); release may proceed. */
    READY_FOR_RELEASE("Ready for release", "Verified and cleared for handover or delivery"),

    /** Bag handed to the passenger or signed for by the courier at the delivery address. */
    RELEASED("Released", "Handed over to the passenger or delivered"),

    /** Terminal state: settled, written off or archived. No further transitions. */
    CLOSED("Closed", "Terminal state, no further custody or release activity");

    private final String label;
    private final String description;

    CaseStatus(String label, String description) {
        this.label = label;
        this.description = description;
    }

    public String label() {
        return label;
    }

    public String description() {
        return description;
    }

    /** States this status may legally move to. */
    public Set<CaseStatus> allowedTransitions() {
        return switch (this) {
            case REPORTED -> Collections.unmodifiableSet(EnumSet.of(SEARCHING, CLOSED));
            case SEARCHING -> Collections.unmodifiableSet(EnumSet.of(LOCATED, CLOSED));
            // A located bag can fall back to SEARCHING when a follow-up scan disproves the match.
            case LOCATED -> Collections.unmodifiableSet(EnumSet.of(IN_CUSTODY, SEARCHING));
            case IN_CUSTODY -> Collections.unmodifiableSet(EnumSet.of(READY_FOR_RELEASE));
            // Failed passenger verification pushes the bag back into custody rather than out of the system.
            case READY_FOR_RELEASE -> Collections.unmodifiableSet(EnumSet.of(RELEASED, IN_CUSTODY));
            case RELEASED -> Collections.unmodifiableSet(EnumSet.of(CLOSED));
            case CLOSED -> Set.of();
        };
    }

    public boolean canTransitionTo(CaseStatus target) {
        return target != null && allowedTransitions().contains(target);
    }

    /** True once the case owns a physical bag and therefore a custody record. */
    public boolean holdsPhysicalBag() {
        return this == IN_CUSTODY || this == READY_FOR_RELEASE;
    }

    /** True when the case is still being worked and counts towards open workload. */
    public boolean isOpen() {
        return this != RELEASED && this != CLOSED;
    }

    public boolean isTerminal() {
        return this == CLOSED;
    }

    /** Case-insensitive parse used at the protocol and servlet boundaries. */
    public static CaseStatus parse(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("Case status is required");
        }
        return valueOf(raw.trim().toUpperCase(java.util.Locale.ROOT));
    }
}
