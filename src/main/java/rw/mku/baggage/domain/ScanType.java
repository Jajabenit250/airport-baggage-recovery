package rw.mku.baggage.domain;

import java.util.Locale;

/** Kind of tag read reported by a scanner device over the TCP protocol. */
public enum ScanType {

    /** Bag seen on a belt, chute or sortation loop. */
    SIGHTING("Sighting", false),

    /** Bag physically pulled and identified by an operator. */
    MATCH("Positive match", true),

    /** Bag placed into a storage location. */
    STORE("Stored", true),

    /** Bag removed from a storage location. */
    RETRIEVE("Retrieved", true),

    /** Bag loaded onto a delivery vehicle. */
    LOAD("Loaded for delivery", true),

    /** Bag handed over at the delivery address. */
    HANDOVER("Handover", true);

    private final String label;
    private final boolean custodyRelevant;

    ScanType(String label, boolean custodyRelevant) {
        this.label = label;
        this.custodyRelevant = custodyRelevant;
    }

    public String label() {
        return label;
    }

    /**
     * True when the scan is strong enough to move a case forward. A bare SIGHTING is advisory:
     * it enriches the scan trail but never changes custody, which is what stops a duplicated
     * belt read from silently "locating" a bag.
     */
    public boolean isCustodyRelevant() {
        return custodyRelevant;
    }

    public static ScanType parse(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("Scan type is required");
        }
        return valueOf(raw.trim().toUpperCase(Locale.ROOT));
    }
}
