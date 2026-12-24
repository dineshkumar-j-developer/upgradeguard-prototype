package com.upgradeguard.dependency.upgrade;

import java.util.List;

/**
 * Records a resolved version (and/or scope or directness) change for an artifact
 * present in both the before- and after-upgrade dependency graphs.
 *
 * <p>A version change is a factual dependency graph change, not automatically
 * a compatibility conflict or build failure.
 */
public record VersionChange(
        String artifactKey,
        String groupId,
        String artifactId,
        String type,
        String classifier,
        String beforeVersion,
        String afterVersion,
        String beforeScope,
        String afterScope,
        boolean beforeDirect,
        boolean afterDirect,
        List<List<String>> beforePaths,
        List<List<String>> afterPaths
) {
    public VersionChange {
        beforePaths = beforePaths == null ? List.of() : beforePaths.stream().map(List::copyOf).toList();
        afterPaths = afterPaths == null ? List.of() : afterPaths.stream().map(List::copyOf).toList();
    }
}
