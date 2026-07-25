package rw.mku.baggage.domain.policy;

import rw.mku.baggage.domain.MishandlingType;
import rw.mku.baggage.domain.Priority;
import rw.mku.baggage.domain.model.BaggageCase;

import java.time.Duration;
import java.time.Instant;

/**
 * Baseline rule: start from the kind of mishandling, then escalate as the case ages.
 *
 * <p>Ageing escalation exists so a low-priority case cannot sit at the bottom of the queue for
 * ever — a bag missing for two days outranks one reported ten minutes ago regardless of how it
 * was classified at the desk.</p>
 */
public final class StandardSearchPriorityPolicy implements SearchPriorityPolicy {

    private static final Duration FIRST_ESCALATION = Duration.ofHours(24);
    private static final Duration SECOND_ESCALATION = Duration.ofHours(48);

    @Override
    public Priority prioritise(BaggageCase baggageCase, Instant now) {
        Priority base = switch (baggageCase.mishandlingType()) {
            case PILFERED -> Priority.HIGH;          // security incident, treat as urgent
            case MISSING -> Priority.STANDARD;
            case MISROUTED -> Priority.STANDARD;
            case DAMAGED -> Priority.LOW;            // bag is in hand; only the claim is open
        };

        if (!baggageCase.isOpen()) {
            return base;
        }

        Duration age = baggageCase.age(now);
        int steps = 0;
        if (age.compareTo(SECOND_ESCALATION) >= 0) {
            steps = 2;
        } else if (age.compareTo(FIRST_ESCALATION) >= 0) {
            steps = 1;
        }
        return escalate(base, steps);
    }

    private static Priority escalate(Priority from, int steps) {
        Priority[] ladder = { Priority.LOW, Priority.STANDARD, Priority.HIGH, Priority.CRITICAL };
        int index = Math.min(ladder.length - 1, indexOf(ladder, from) + steps);
        return ladder[index];
    }

    private static int indexOf(Priority[] ladder, Priority value) {
        for (int i = 0; i < ladder.length; i++) {
            if (ladder[i] == value) {
                return i;
            }
        }
        return 0;
    }

    /** Exposed for the report legend so the UI can explain why a case sits where it does. */
    public String explain(MishandlingType type) {
        return switch (type) {
            case PILFERED -> "Pilferage is treated as a security incident and starts at HIGH.";
            case MISSING, MISROUTED -> "Untraced bags start at STANDARD and escalate with age.";
            case DAMAGED -> "The bag is already with us, so the claim starts at LOW.";
        };
    }

    @Override
    public String name() {
        return "standard-ageing";
    }
}
