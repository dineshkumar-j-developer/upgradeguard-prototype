package com.upgradeguard.analysis.dto;

import com.upgradeguard.dependency.discovery.ContextEffectiveModelResult;
import com.upgradeguard.dependency.discovery.DiscoveryDiagnostic;
import com.upgradeguard.dependency.discovery.EffectiveModelStatus;
import com.upgradeguard.dependency.graph.ModuleDependencyGraph;
import com.upgradeguard.dependency.graph.ResolutionStatus;

import java.util.List;

/**
 * JSON-friendly combined view of a context's effective Maven model summary and
 * resolved transitive dependency graph.
 */
public record ContextGraphDto(
        String contextId,
        ResolutionStatus status,
        EffectiveModelStatus effectiveModelStatus,
        List<String> activeProfileIds,
        List<ModuleDependencyGraph> moduleGraphs,
        List<DiscoveryDiagnostic> diagnostics,
        String failureReason
) {
}
