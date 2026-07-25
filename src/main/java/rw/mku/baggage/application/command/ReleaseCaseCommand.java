package rw.mku.baggage.application.command;

import java.time.Instant;

/**
 * A request to hand a bag over to its owner.
 *
 * <p>The supervisor fields are all-or-nothing; the service rejects a partially filled approval
 * rather than releasing a bag on a signature with no stated reason.</p>
 *
 * @param caseReference      case being released
 * @param presentedDocument  last characters of the document the passenger showed
 * @param presentedTagStub   claim-tag stub the passenger produced
 * @param identityConfirmed  agent's positive identity confirmation
 * @param supervisorId       approving supervisor for an exceptional release
 * @param supervisorName     approving supervisor's name, recorded on the receipt
 * @param supervisorReason   stated reason for the exception
 * @param supervisorApprovedAt when the approval was given, used to check it has not expired
 * @param requestId          client idempotency key
 */
public record ReleaseCaseCommand(String caseReference,
                                 String presentedDocument,
                                 String presentedTagStub,
                                 boolean identityConfirmed,
                                 Long supervisorId,
                                 String supervisorName,
                                 String supervisorReason,
                                 Instant supervisorApprovedAt,
                                 String requestId) {

    public static ReleaseCaseCommand standard(String caseReference, String document,
                                              String tagStub, boolean identityConfirmed,
                                              String requestId) {
        return new ReleaseCaseCommand(caseReference, document, tagStub, identityConfirmed,
                null, null, null, null, requestId);
    }

    public boolean hasSupervisorApproval() {
        return supervisorId != null;
    }
}
