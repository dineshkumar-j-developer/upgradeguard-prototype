package com.upgradeguard.dependency.graph;

import java.util.List;

/**
 * Directed dependency edge preserving declared vs. resolved versions, scope
 * propagation metadata, conflict winners, full root-to-node path, and depth.
 */
public record DependencyEdgeInfo(
        String parentNodeId,
        String childNodeId,
        String groupId,
        String artifactId,
        String declaredVersion,
        String resolvedVersion,
        String scope,
        String originalScope,
        boolean optional,
        int depth,
        DependencyEdgeOutcome outcome,
        String winnerNodeId,
        String winnerVersion,
        List<String> path,
        String reason
) {
    public DependencyEdgeInfo {
        path = path == null ? List.of() : List.copyOf(path);
    }
}
