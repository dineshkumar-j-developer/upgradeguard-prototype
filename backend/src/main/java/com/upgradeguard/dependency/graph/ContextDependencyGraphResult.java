package com.upgradeguard.dependency.graph;

import com.upgradeguard.dependency.discovery.DiscoveryDiagnostic;
import com.upgradeguard.dependency.discovery.EffectiveModelStatus;
import com.upgradeguard.dependency.discovery.MavenBuildContext;

import java.util.List;

/**
 * Resolved dependency graphs for a single {@link MavenBuildContext}.
 */
public record ContextDependencyGraphResult(
        String contextId,
        MavenBuildContext context,
        ResolutionStatus status,
        EffectiveModelStatus effectiveModelStatus,
        List<String> activeProfileIds,
        List<ModuleDependencyGraph> moduleGraphs,
        List<DiscoveryDiagnostic> diagnostics,
        String failureReason
) {
    public ContextDependencyGraphResult {
        activeProfileIds = activeProfileIds == null ? List.of() : List.copyOf(activeProfileIds);
        moduleGraphs = moduleGraphs == null ? List.of() : List.copyOf(moduleGraphs);
        diagnostics = diagnostics == null ? List.of() : List.copyOf(diagnostics);
    }
}
