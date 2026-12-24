package com.upgradeguard.dependency.reduction;

import com.upgradeguard.dependency.graph.ResolutionStatus;
import com.upgradeguard.dependency.signature.ImpactSignaturePayload;

import java.util.List;

/**
 * A group of build contexts sharing an identical canonical impact signature.
 */
public record ContextGroup(
        String groupId,
        String signatureHash,
        String representativeContextId,
        String representativeSelectionReason,
        List<String> memberContextIds,
        int memberCount,
        ResolutionStatus beforeStatus,
        ResolutionStatus afterStatus,
        ImpactSignaturePayload payload,
        String equivalenceNote
) {
    public ContextGroup {
        memberContextIds = memberContextIds == null ? List.of() : List.copyOf(memberContextIds);
    }
}
