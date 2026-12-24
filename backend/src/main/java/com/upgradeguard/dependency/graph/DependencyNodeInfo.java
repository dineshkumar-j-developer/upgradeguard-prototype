package com.upgradeguard.dependency.graph;

import java.util.List;

/**
 * Resolved artifact node within a module's dependency graph.
 */
public record DependencyNodeInfo(
        String nodeId,
        String groupId,
        String artifactId,
        String version,
        String type,
        String classifier,
        String scope,
        boolean optional,
        boolean direct,
        int minDepth,
        boolean resolved,
        boolean managedVersion,
        boolean managedScope,
        List<String> relocatedFrom,
        List<List<String>> paths,
        String resolutionError
) {
    public DependencyNodeInfo {
        type = (type == null || type.isBlank()) ? "jar" : type;
        classifier = classifier == null ? "" : classifier;
        scope = (scope == null || scope.isBlank()) ? "compile" : scope;
        relocatedFrom = relocatedFrom == null ? List.of() : List.copyOf(relocatedFrom);
        paths = paths == null
                ? List.of()
                : paths.stream().map(List::copyOf).toList();
    }
}
