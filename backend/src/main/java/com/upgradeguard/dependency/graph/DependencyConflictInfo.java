package com.upgradeguard.dependency.graph;

/**
 * Records a Maven mediation event where a different version of the same
 * artifact key was omitted in favor of the selected winner.
 */
public record DependencyConflictInfo(
        String artifactKey,
        String selectedNodeId,
        String selectedVersion,
        String omittedVersion,
        String winnerPath,
        String omittedPath,
        String reason
) {
}
