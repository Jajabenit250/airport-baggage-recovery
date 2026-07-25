package rw.mku.baggage.domain;

import java.util.Locale;

/** How the bag was mishandled, as classified by the agent at case registration. */
public enum MishandlingType {

    /** Bag never arrived on the belt and cannot be located at the arrival station. */
    MISSING("Missing", true),

    /** Bag arrived but is physically damaged; damage notes and photos are mandatory. */
    DAMAGED("Damaged", false),

    /** Bag arrived at the wrong station or on the wrong flight. */
    MISROUTED("Misrouted", true),

    /** Bag arrived open or light; contents reported missing. Security is notified. */
    PILFERED("Pilfered", false);

    private final String label;
    private final boolean requiresSearch;

    MishandlingType(String label, boolean requiresSearch) {
        this.label = label;
        this.requiresSearch = requiresSearch;
    }

    public String label() {
        return label;
    }

    /** MISSING and MISROUTED bags must enter the search workflow; the others are already in hand. */
    public boolean requiresSearch() {
        return requiresSearch;
    }

    /** DAMAGED and PILFERED cases are invalid without evidence attached. */
    public boolean requiresEvidence() {
        return this == DAMAGED || this == PILFERED;
    }

    public static MishandlingType parse(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("Mishandling type is required");
        }
        return valueOf(raw.trim().toUpperCase(Locale.ROOT));
    }
}
