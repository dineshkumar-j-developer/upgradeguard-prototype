package com.upgradeguard.dependency.upgrade;

import com.upgradeguard.dependency.graph.ResolutionStatus;

import java.util.List;

/**
 * Aggregated before/after upgrade comparison for a single build context.
 *
 * <p>Explicitly separates factual graph changes, potential Maven mediation
 * conflicts, and actual resolution failures.
 */
public record ContextUpgradeComparisonResult(
        String contextId,
        List<String> activeProfileIds,
        ResolutionStatus beforeStatus,
        ResolutionStatus afterStatus,
        List<AppliedUpgradeModification> appliedModifications,
        List<ModuleGraphComparison> moduleComparisons,
        boolean hasGraphChanges,
        boolean hasPotentialConflicts,
        boolean hasResolutionFailures,
        String failureSummary
) {
    public ContextUpgradeComparisonResult {
        activeProfileIds = activeProfileIds == null ? List.of() : List.copyOf(activeProfileIds);
        appliedModifications = appliedModifications == null ? List.of() : List.copyOf(appliedModifications);
        moduleComparisons = moduleComparisons == null ? List.of() : List.copyOf(moduleComparisons);
    }
}
