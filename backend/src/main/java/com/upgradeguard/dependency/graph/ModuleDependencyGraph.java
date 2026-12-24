package com.upgradeguard.dependency.graph;

import com.upgradeguard.dependency.discovery.DiscoveryDiagnostic;

import java.util.List;

/**
 * Structured, deterministically ordered dependency graph for a single Maven
 * module within a specific build context.
 */
public record ModuleDependencyGraph(
        String sourceFile,
        String rootNodeId,
        ResolutionStatus status,
        List<DependencyNodeInfo> nodes,
        List<DependencyEdgeInfo> edges,
        List<DependencyConflictInfo> conflicts,
        List<UnresolvedArtifactInfo> unresolvedArtifacts,
        List<DiscoveryDiagnostic> diagnostics
) {
    public ModuleDependencyGraph {
        nodes = nodes == null ? List.of() : List.copyOf(nodes);
        edges = edges == null ? List.of() : List.copyOf(edges);
        conflicts = conflicts == null ? List.of() : List.copyOf(conflicts);
        unresolvedArtifacts = unresolvedArtifacts == null ? List.of() : List.copyOf(unresolvedArtifacts);
        diagnostics = diagnostics == null ? List.of() : List.copyOf(diagnostics);
    }
}
