package com.upgradeguard.dependency.discovery;

import java.util.List;

/**
 * Snapshot of a single effective Maven POM produced during Checkpoint 2 model
 * building, retaining the full metadata required by Maven Resolver in Checkpoint 3.
 */
public record EffectivePomModel(
        String sourceFile,
        String groupId,
        String artifactId,
        String version,
        String packaging,
        List<EffectiveDependencyEntry> dependencies,
        List<EffectiveDependencyEntry> managedDependencies,
        List<EffectiveRepository> repositories,
        List<String> activeProfileIds,
        EffectiveModelStatus status
) {
    public EffectivePomModel {
        packaging = (packaging == null || packaging.isBlank()) ? "jar" : packaging;
        dependencies = dependencies == null ? List.of() : List.copyOf(dependencies);
        managedDependencies = managedDependencies == null ? List.of() : List.copyOf(managedDependencies);
        repositories = repositories == null ? List.of() : List.copyOf(repositories);
        activeProfileIds = activeProfileIds == null ? List.of() : List.copyOf(activeProfileIds);
    }
}
