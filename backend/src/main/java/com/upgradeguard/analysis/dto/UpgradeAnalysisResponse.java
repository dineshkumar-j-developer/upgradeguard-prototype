package com.upgradeguard.analysis.dto;

import com.upgradeguard.dependency.reduction.ContextReductionResult;
import com.upgradeguard.dependency.signature.ImpactSignature;
import com.upgradeguard.dependency.upgrade.UpgradeProposal;

import java.time.Instant;
import java.util.List;

/**
 * Consolidated response returned by upgrade analysis endpoints.
 */
public record UpgradeAnalysisResponse(
        String analysisId,
        String projectId,
        String repositoryUrl,
        Instant analyzedAt,
        UpgradeProposal proposal,
        int contextCount,
        int distinctSignatureCount,
        int reductionCount,
        double reductionPercentage,
        boolean hasAnyGraphChanges,
        boolean hasAnyPotentialConflicts,
        boolean hasAnyResolutionFailures,
        List<ContextComparisonDto> comparisons,
        List<ImpactSignature> signatures,
        ContextReductionResult reduction
) {
}
