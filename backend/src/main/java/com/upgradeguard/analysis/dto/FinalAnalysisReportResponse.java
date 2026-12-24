package com.upgradeguard.analysis.dto;

import com.upgradeguard.dependency.discovery.DiscoveryDiagnostic;
import com.upgradeguard.dependency.reduction.ContextReductionResult;
import com.upgradeguard.dependency.signature.ImpactSignature;
import com.upgradeguard.dependency.upgrade.AppliedUpgradeModification;
import com.upgradeguard.dependency.upgrade.UpgradeProposal;

import java.time.Instant;
import java.util.List;

/**
 * Consolidated final UpgradeGuard analysis report structured into independent
 * sections for React dashboard rendering.
 */
public record FinalAnalysisReportResponse(
        String analysisId,
        String projectId,
        Instant generatedAt,
        String overallStatus,
        ProjectSummaryDto project,
        UpgradeProposal proposal,
        List<AppliedUpgradeModification> upgradeOrigins,
        DependencyGraphsSectionDto dependencyGraphs,
        List<ContextComparisonDto> comparisons,
        List<ImpactSignature> signatures,
        ContextReductionResult reduction,
        ValidationSummaryDto validationSummary,
        List<DiscoveryDiagnostic> diagnostics,
        List<String> knownLimitations,
        List<String> recommendations
) {
    public record ProjectSummaryDto(
            String name,
            String description,
            String repositoryUrl,
            String owner,
            String repository,
            String defaultBranch,
            String commitSha
    ) {
    }

    public record DependencyGraphsSectionDto(
            List<ContextGraphDto> beforeGraphs,
            List<ContextGraphDto> afterGraphs
    ) {
    }
}
