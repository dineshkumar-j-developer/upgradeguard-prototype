package com.upgradeguard.dependency.upgrade;

import com.upgradeguard.dependency.graph.DependencyConflictInfo;
import com.upgradeguard.dependency.graph.DependencyNodeInfo;
import com.upgradeguard.dependency.graph.ResolutionStatus;
import com.upgradeguard.dependency.graph.UnresolvedArtifactInfo;

import java.util.List;

/**
 * Before/after dependency graph comparison for a single Maven module inside a
 * specific build context.
 */
public record ModuleGraphComparison(
        String sourceFile,
        ResolutionStatus beforeStatus,
        ResolutionStatus afterStatus,
        List<DependencyNodeInfo> addedDependencies,
        List<DependencyNodeInfo> removedDependencies,
        List<VersionChange> versionChanges,
        List<RelationshipChange> relationshipChanges,
        List<DependencyConflictInfo> addedConflicts,
        List<DependencyConflictInfo> removedConflicts,
        List<UnresolvedArtifactInfo> beforeUnresolvedArtifacts,
        List<UnresolvedArtifactInfo> afterUnresolvedArtifacts
) {
    public ModuleGraphComparison {
        addedDependencies = addedDependencies == null ? List.of() : List.copyOf(addedDependencies);
        removedDependencies = removedDependencies == null ? List.of() : List.copyOf(removedDependencies);
        versionChanges = versionChanges == null ? List.of() : List.copyOf(versionChanges);
        relationshipChanges = relationshipChanges == null ? List.of() : List.copyOf(relationshipChanges);
        addedConflicts = addedConflicts == null ? List.of() : List.copyOf(addedConflicts);
        removedConflicts = removedConflicts == null ? List.of() : List.copyOf(removedConflicts);
        beforeUnresolvedArtifacts = beforeUnresolvedArtifacts == null ? List.of() : List.copyOf(beforeUnresolvedArtifacts);
        afterUnresolvedArtifacts = afterUnresolvedArtifacts == null ? List.of() : List.copyOf(afterUnresolvedArtifacts);
    }

    public boolean hasGraphChanges() {
        return !addedDependencies.isEmpty()
                || !removedDependencies.isEmpty()
                || !versionChanges.isEmpty()
                || !relationshipChanges.isEmpty();
    }

    public boolean hasPotentialConflicts() {
        return !addedConflicts.isEmpty();
    }

    public boolean hasResolutionFailures() {
        return beforeStatus != ResolutionStatus.SUCCESS
                || afterStatus != ResolutionStatus.SUCCESS
                || !beforeUnresolvedArtifacts.isEmpty()
                || !afterUnresolvedArtifacts.isEmpty();
    }
}
