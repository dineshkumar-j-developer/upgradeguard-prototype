package com.upgradeguard.dependency.discovery;

import java.util.List;

/**
 * Full effective dependency or dependency-management entry preserving type,
 * classifier, and exclusions for downstream Maven Resolver graph construction.
 */
public record EffectiveDependencyEntry(
        String groupId,
        String artifactId,
        String version,
        String type,
        String classifier,
        String scope,
        boolean optional,
        List<DependencyExclusion> exclusions,
        String sourceFile,
        String originType
) {
    public EffectiveDependencyEntry {
        type = (type == null || type.isBlank()) ? "jar" : type;
        classifier = classifier == null ? "" : classifier;
        scope = (scope == null || scope.isBlank()) ? "compile" : scope;
        exclusions = exclusions == null ? List.of() : List.copyOf(exclusions);
    }
}
