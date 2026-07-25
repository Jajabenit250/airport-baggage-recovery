package rw.mku.baggage.domain.model;

import rw.mku.baggage.domain.exception.ValidationException;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Evidence attached to a damaged or pilfered bag.
 *
 * <p>Photographs are referenced by SHA-256 hash rather than stored inline: the hash proves the
 * image was not swapped after the fact, and the bytes stay in the evidence store where retention
 * rules apply. The list is defensively copied so a caller cannot mutate accepted evidence.</p>
 *
 * @param notes       what the agent observed
 * @param photoHashes SHA-256 hex digests of the attached photographs
 * @param recordedAt  when the evidence was captured
 */
public record DamageReport(String notes, List<String> photoHashes, Instant recordedAt) {

    private static final Pattern SHA256_HEX = Pattern.compile("^[0-9a-f]{64}$");

    public DamageReport {
        var errors = new ValidationException.Collector();
        notes = notes == null ? null : notes.trim();
        photoHashes = photoHashes == null ? List.of() : List.copyOf(photoHashes);

        errors.check(notes != null && notes.length() >= 10, "damageNotes",
                "must describe the damage in at least 10 characters");
        errors.check(notes == null || notes.length() <= 2000, "damageNotes",
                "must be at most 2000 characters");
        errors.check(recordedAt != null, "recordedAt", "is required");
        for (String hash : photoHashes) {
            if (hash == null || !SHA256_HEX.matcher(hash.toLowerCase(Locale.ROOT)).matches()) {
                errors.reject("photoHashes", "must all be lower-case SHA-256 hex digests");
                break;
            }
        }
        errors.check(photoHashes.size() <= 12, "photoHashes", "must be at most 12 photographs");
        errors.throwIfInvalid("Damage report");

        photoHashes = photoHashes.stream().map(h -> h.toLowerCase(Locale.ROOT)).toList();
    }

    public static DamageReport of(String notes, List<String> photoHashes) {
        return new DamageReport(notes, photoHashes, Instant.now());
    }

    public boolean hasPhotographs() {
        return !photoHashes.isEmpty();
    }

    public int photoCount() {
        return photoHashes.size();
    }
}
