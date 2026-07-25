package rw.mku.baggage.application.dto;

import rw.mku.baggage.domain.model.BaggageCase;
import rw.mku.baggage.domain.model.CustodyTransfer;
import rw.mku.baggage.domain.model.DeliveryTask;
import rw.mku.baggage.domain.model.ReleaseRecord;
import rw.mku.baggage.domain.model.ScanEvent;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Everything a case screen needs, assembled in one transaction.
 *
 * <p>Returning a composed view rather than letting the UI make five repository calls keeps the
 * Swing timeline and the dashboard consistent: the scans, the custody chain and the release
 * receipt all come from the same database snapshot, so the timeline cannot show a release whose
 * final custody link is missing.</p>
 *
 * <p>{@code custodianNames} is a small denormalised map so the views never hold a repository —
 * a view that can query is a view that can freeze the EDT.</p>
 *
 * @param baggageCase    the case itself
 * @param scans          scan trail ordered by device time
 * @param custodyChain   chain of custody, oldest first
 * @param releaseReceipt release record when the bag has been handed over
 * @param delivery       courier task when one exists
 * @param custodianNames user id to display name for everyone appearing in the chain
 */
public record CaseDetail(BaggageCase baggageCase,
                         List<ScanEvent> scans,
                         List<CustodyTransfer> custodyChain,
                         ReleaseRecord releaseReceipt,
                         DeliveryTask delivery,
                         Map<Long, String> custodianNames) {

    public CaseDetail {
        scans = List.copyOf(scans);
        custodyChain = List.copyOf(custodyChain);
        custodianNames = Map.copyOf(custodianNames);
    }

    public Optional<ReleaseRecord> release() {
        return Optional.ofNullable(releaseReceipt);
    }

    public Optional<DeliveryTask> deliveryTask() {
        return Optional.ofNullable(delivery);
    }

    /** Display name for a custodian id, falling back to the id when the account is gone. */
    public String nameOf(Long userId) {
        if (userId == null) {
            return "—";
        }
        return custodianNames.getOrDefault(userId, "user #" + userId);
    }

    /** Current holder of the bag, or empty when nobody holds it. */
    public Optional<String> currentCustodianName() {
        return baggageCase.custodian().map(this::nameOf);
    }

    public boolean hasCustodyHistory() {
        return !custodyChain.isEmpty();
    }
}
