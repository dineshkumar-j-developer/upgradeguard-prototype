package com.upgradeguard.dependency.graph;

/**
 * Records an artifact that failed descriptor collection or artifact resolution.
 */
public record UnresolvedArtifactInfo(
        String coordinate,
        String reason,
        String repositoryInfo
) {
}
