package com.upgradeguard.dependency.signature;

import com.upgradeguard.dependency.graph.ResolutionStatus;

import java.util.List;

/**
 * Canonical, deterministically ordered payload representing all dependency-impact
 * dimensions captured by an {@link ImpactSignature}.
 *
 * <p>Analysis status and resolution failures are always included so a failed or
 * partial run can never be equated with a successful run.
 */
public record ImpactSignaturePayload(
        ResolutionStatus beforeStatus,
        ResolutionStatus afterStatus,
        boolean hasResolutionFailures,
        List<String> unresolvedBefore,
        List<String> unresolvedAfter,
        List<String> addedDependencies,
        List<String> removedDependencies,
        List<String> versionChanges,
        List<String> relationshipChanges,
        List<String> addedConflicts,
        List<String> removedConflicts
) {
    public ImpactSignaturePayload {
        unresolvedBefore = unresolvedBefore == null ? List.of() : List.copyOf(unresolvedBefore);
        unresolvedAfter = unresolvedAfter == null ? List.of() : List.copyOf(unresolvedAfter);
        addedDependencies = addedDependencies == null ? List.of() : List.copyOf(addedDependencies);
        removedDependencies = removedDependencies == null ? List.of() : List.copyOf(removedDependencies);
        versionChanges = versionChanges == null ? List.of() : List.copyOf(versionChanges);
        relationshipChanges = relationshipChanges == null ? List.of() : List.copyOf(relationshipChanges);
        addedConflicts = addedConflicts == null ? List.of() : List.copyOf(addedConflicts);
        removedConflicts = removedConflicts == null ? List.of() : List.copyOf(removedConflicts);
    }
}
