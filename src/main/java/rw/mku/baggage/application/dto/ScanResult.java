package rw.mku.baggage.application.dto;

import rw.mku.baggage.domain.CaseStatus;
import rw.mku.baggage.domain.model.CaseReference;
import rw.mku.baggage.domain.model.ScanEvent;

import java.util.Optional;

/**
 * Outcome of accepting a scan, shaped for the protocol acknowledgement.
 *
 * <p>The client needs to distinguish four things, and a boolean cannot carry them: the scan was
 * stored; the scan was a replay of one already stored; the scan matched a case and moved it on;
 * the scan matched nothing and is being held for a case that does not exist yet. A handheld shows
 * a different message and a different colour for each.</p>
 *
 * @param scan           the stored scan, original one on a replay
 * @param duplicate      true when this request id had already been accepted
 * @param matchedCase    case the scan was attached to, absent when the tag is unknown
 * @param statusAfter    case status after the scan, absent when no case matched
 * @param advancedCase   true when this scan moved the case forward in its lifecycle
 * @param note           short human-readable explanation for the device display
 */
public record ScanResult(ScanEvent scan,
                         boolean duplicate,
                         CaseReference matchedCase,
                         CaseStatus statusAfter,
                         boolean advancedCase,
                         String note) {

    public static ScanResult unmatched(ScanEvent scan) {
        return new ScanResult(scan, false, null, null, false,
                "Scan stored; no open case for this tag yet");
    }

    public static ScanResult replay(ScanEvent original) {
        return new ScanResult(original, true, original.caseReference(), null, false,
                "Duplicate request id; original scan returned");
    }

    public Optional<CaseReference> caseReference() {
        return Optional.ofNullable(matchedCase);
    }

    public Optional<CaseStatus> caseStatus() {
        return Optional.ofNullable(statusAfter);
    }

    public boolean isMatched() {
        return matchedCase != null;
    }
}
