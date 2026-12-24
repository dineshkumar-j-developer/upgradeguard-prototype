package com.upgradeguard.dependency.discovery;

/**
 * Maven dependency exclusion coordinates ({@code groupId:artifactId}).
 */
public record DependencyExclusion(
        String groupId,
        String artifactId
) {
}
