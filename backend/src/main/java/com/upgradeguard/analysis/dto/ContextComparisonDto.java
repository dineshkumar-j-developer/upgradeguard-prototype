package com.upgradeguard.analysis.dto;

import com.upgradeguard.dependency.graph.DependencyConflictInfo;
import com.upgradeguard.dependency.graph.DependencyNodeInfo;
import com.upgradeguard.dependency.graph.ResolutionStatus;
import com.upgradeguard.dependency.graph.UnresolvedArtifactInfo;
import com.upgradeguard.dependency.upgrade.AppliedUpgradeModification;
import com.upgradeguard.dependency.upgrade.RelationshipChange;
import com.upgradeguard.dependency.upgrade.VersionChange;

import java.util.List;

/**
 * Frontend-friendly comparison view distinguishing added, removed, upgraded,
 * downgraded, unchanged dependencies, relationship changes, potential
 * conflicts, and resolution failures.
 */
public record ContextComparisonDto(
        String contextId,
        List<String> activeProfileIds,
        ResolutionStatus beforeStatus,
        ResolutionStatus afterStatus,
        List<AppliedUpgradeModification> appliedModifications,
        List<DependencyNodeInfo> addedDependencies,
        List<DependencyNodeInfo> removedDependencies,
        List<VersionChange> upgradedDependencies,
        List<VersionChange> downgradedDependencies,
        List<VersionChange> otherVersionOrScopeChanges,
        List<String> unchangedDependencyCoordinates,
        List<RelationshipChange> relationshipChanges,
        List<DependencyConflictInfo> potentialConflicts,
        List<DependencyConflictInfo> resolvedConflicts,
        List<UnresolvedArtifactInfo> beforeUnresolvedArtifacts,
        List<UnresolvedArtifactInfo> afterUnresolvedArtifacts,
        boolean hasGraphChanges,
        boolean hasPotentialConflicts,
        boolean hasResolutionFailures,
        String failureSummary
) {
}
