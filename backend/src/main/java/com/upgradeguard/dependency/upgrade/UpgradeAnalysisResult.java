package com.upgradeguard.dependency.upgrade;

import com.upgradeguard.dependency.discovery.BuildContextGenerationResult;
import com.upgradeguard.dependency.discovery.MavenProfileDefinition;
import com.upgradeguard.dependency.graph.ContextDependencyGraphResult;
import com.upgradeguard.dependency.reduction.ContextReductionResult;
import com.upgradeguard.dependency.signature.ImpactSignature;

import java.util.List;

/**
 * Full end-to-end result of evaluating a proposed dependency upgrade across an
 * explicit supported-environment matrix.
 */
public record UpgradeAnalysisResult(
        UpgradeProposal proposal,
        List<MavenProfileDefinition> discoveredProfiles,
        BuildContextGenerationResult contextGenerationResult,
        List<ContextDependencyGraphResult> beforeGraphs,
        List<ContextDependencyGraphResult> afterGraphs,
        List<ContextUpgradeComparisonResult> comparisons,
        List<ImpactSignature> signatures,
        ContextReductionResult reductionResult
) {
    public UpgradeAnalysisResult {
        discoveredProfiles = discoveredProfiles == null ? List.of() : List.copyOf(discoveredProfiles);
        beforeGraphs = beforeGraphs == null ? List.of() : List.copyOf(beforeGraphs);
        afterGraphs = afterGraphs == null ? List.of() : List.copyOf(afterGraphs);
        comparisons = comparisons == null ? List.of() : List.copyOf(comparisons);
        signatures = signatures == null ? List.of() : List.copyOf(signatures);
    }
}
