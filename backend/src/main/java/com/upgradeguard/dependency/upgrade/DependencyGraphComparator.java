package com.upgradeguard.dependency.upgrade;

import com.upgradeguard.dependency.graph.ContextDependencyGraphResult;
import com.upgradeguard.dependency.graph.DependencyConflictInfo;
import com.upgradeguard.dependency.graph.DependencyNodeInfo;
import com.upgradeguard.dependency.graph.ModuleDependencyGraph;
import com.upgradeguard.dependency.graph.ResolutionStatus;
import com.upgradeguard.dependency.graph.UnresolvedArtifactInfo;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Compares before- and after-upgrade dependency graphs for a build context and
 * produces a deterministically ordered diff distinguishing graph changes,
 * potential mediation conflicts, and actual resolution failures.
 */
@Component
public class DependencyGraphComparator {

    public ContextUpgradeComparisonResult compare(
            ContextDependencyGraphResult beforeResult,
            ContextDependencyGraphResult afterResult,
            List<AppliedUpgradeModification> appliedModifications
    ) {
        Objects.requireNonNull(beforeResult, "beforeResult must not be null");
        Objects.requireNonNull(afterResult, "afterResult must not be null");

        Map<String, ModuleDependencyGraph> beforeModules = new TreeMap<>();
        for (ModuleDependencyGraph g : beforeResult.moduleGraphs()) {
            beforeModules.put(g.sourceFile(), g);
        }

        Map<String, ModuleDependencyGraph> afterModules = new TreeMap<>();
        for (ModuleDependencyGraph g : afterResult.moduleGraphs()) {
            afterModules.put(g.sourceFile(), g);
        }

        Set<String> allModulePaths = new TreeSet<>();
        allModulePaths.addAll(beforeModules.keySet());
        allModulePaths.addAll(afterModules.keySet());

        List<ModuleGraphComparison> moduleComparisons = new ArrayList<>();
        boolean hasGraphChanges = false;
        boolean hasPotentialConflicts = false;
        boolean hasResolutionFailures =
                beforeResult.status() != ResolutionStatus.SUCCESS
                        || afterResult.status() != ResolutionStatus.SUCCESS;

        for (String modulePath : allModulePaths) {
            ModuleGraphComparison comparison = compareModule(
                    modulePath,
                    beforeModules.get(modulePath),
                    afterModules.get(modulePath)
            );
            moduleComparisons.add(comparison);
            hasGraphChanges = hasGraphChanges || comparison.hasGraphChanges();
            hasPotentialConflicts = hasPotentialConflicts || comparison.hasPotentialConflicts();
            hasResolutionFailures = hasResolutionFailures || comparison.hasResolutionFailures();
        }

        String failureSummary = null;
        if (hasResolutionFailures) {
            List<String> parts = new ArrayList<>();
            if (beforeResult.status() != ResolutionStatus.SUCCESS) {
                parts.add("before=" + beforeResult.status()
                        + (beforeResult.failureReason() != null ? " (" + beforeResult.failureReason() + ")" : ""));
            }
            if (afterResult.status() != ResolutionStatus.SUCCESS) {
                parts.add("after=" + afterResult.status()
                        + (afterResult.failureReason() != null ? " (" + afterResult.failureReason() + ")" : ""));
            }
            failureSummary = String.join("; ", parts);
        }

        return new ContextUpgradeComparisonResult(
                beforeResult.contextId(),
                beforeResult.activeProfileIds(),
                beforeResult.status(),
                afterResult.status(),
                appliedModifications,
                moduleComparisons,
                hasGraphChanges,
                hasPotentialConflicts,
                hasResolutionFailures,
                failureSummary
        );
    }

    private ModuleGraphComparison compareModule(
            String sourceFile,
            ModuleDependencyGraph beforeGraph,
            ModuleDependencyGraph afterGraph
    ) {
        ResolutionStatus beforeStatus = beforeGraph == null ? ResolutionStatus.FAILED : beforeGraph.status();
        ResolutionStatus afterStatus = afterGraph == null ? ResolutionStatus.FAILED : afterGraph.status();

        Map<String, DependencyNodeInfo> beforeNodes = indexNodesByArtifactKey(beforeGraph);
        Map<String, DependencyNodeInfo> afterNodes = indexNodesByArtifactKey(afterGraph);

        Set<String> allKeys = new TreeSet<>();
        allKeys.addAll(beforeNodes.keySet());
        allKeys.addAll(afterNodes.keySet());

        List<DependencyNodeInfo> added = new ArrayList<>();
        List<DependencyNodeInfo> removed = new ArrayList<>();
        List<VersionChange> versionChanges = new ArrayList<>();
        List<RelationshipChange> relationshipChanges = new ArrayList<>();

        for (String key : allKeys) {
            DependencyNodeInfo before = beforeNodes.get(key);
            DependencyNodeInfo after = afterNodes.get(key);

            if (before == null) {
                added.add(after);
                relationshipChanges.add(new RelationshipChange(
                        key,
                        "DEPENDENCY_ADDED",
                        "Added " + after.nodeId() + " (scope=" + after.scope() + ", depth=" + after.minDepth() + ")",
                        null,
                        firstPathString(after)
                ));
            } else if (after == null) {
                removed.add(before);
                relationshipChanges.add(new RelationshipChange(
                        key,
                        "DEPENDENCY_REMOVED",
                        "Removed " + before.nodeId() + " (scope=" + before.scope() + ", depth=" + before.minDepth() + ")",
                        firstPathString(before),
                        null
                ));
            } else {
                boolean versionDiff = !Objects.equals(before.version(), after.version());
                boolean scopeDiff = !Objects.equals(before.scope(), after.scope());
                boolean directDiff = before.direct() != after.direct();
                boolean depthDiff = before.minDepth() != after.minDepth();

                if (versionDiff || scopeDiff || directDiff) {
                    versionChanges.add(new VersionChange(
                            key,
                            after.groupId(),
                            after.artifactId(),
                            after.type(),
                            after.classifier(),
                            before.version(),
                            after.version(),
                            before.scope(),
                            after.scope(),
                            before.direct(),
                            after.direct(),
                            before.paths(),
                            after.paths()
                    ));
                }

                if (scopeDiff) {
                    relationshipChanges.add(new RelationshipChange(
                            key,
                            "SCOPE_CHANGED",
                            "Scope changed " + before.scope() + " -> " + after.scope(),
                            firstPathString(before),
                            firstPathString(after)
                    ));
                }
                if (directDiff) {
                    relationshipChanges.add(new RelationshipChange(
                            key,
                            "DIRECTNESS_CHANGED",
                            (before.direct() ? "DIRECT" : "TRANSITIVE") + " -> "
                                    + (after.direct() ? "DIRECT" : "TRANSITIVE"),
                            firstPathString(before),
                            firstPathString(after)
                    ));
                }
                if (depthDiff) {
                    relationshipChanges.add(new RelationshipChange(
                            key,
                            "DEPTH_CHANGED",
                            "Min depth changed " + before.minDepth() + " -> " + after.minDepth(),
                            firstPathString(before),
                            firstPathString(after)
                    ));
                }

                Set<String> beforeParents = extractNormalizedParentEdges(before);
                Set<String> afterParents = extractNormalizedParentEdges(after);
                if (!beforeParents.equals(afterParents)) {
                    relationshipChanges.add(new RelationshipChange(
                            key,
                            "PATH_CHANGED",
                            "Parent paths changed from " + beforeParents + " to " + afterParents,
                            String.join(" | ", beforeParents),
                            String.join(" | ", afterParents)
                    ));
                }
            }
        }

        // Compare mediation conflicts explicitly.
        Map<String, DependencyConflictInfo> beforeConflicts = indexConflicts(beforeGraph);
        Map<String, DependencyConflictInfo> afterConflicts = indexConflicts(afterGraph);

        List<DependencyConflictInfo> addedConflicts = afterConflicts.entrySet().stream()
                .filter(e -> !beforeConflicts.containsKey(e.getKey()))
                .map(Map.Entry::getValue)
                .toList();

        List<DependencyConflictInfo> removedConflicts = beforeConflicts.entrySet().stream()
                .filter(e -> !afterConflicts.containsKey(e.getKey()))
                .map(Map.Entry::getValue)
                .toList();

        List<UnresolvedArtifactInfo> beforeUnresolved =
                beforeGraph == null ? List.of() : beforeGraph.unresolvedArtifacts();
        List<UnresolvedArtifactInfo> afterUnresolved =
                afterGraph == null ? List.of() : afterGraph.unresolvedArtifacts();

        relationshipChanges.sort(Comparator
                .comparing(RelationshipChange::artifactKey)
                .thenComparing(RelationshipChange::changeType)
                .thenComparing(r -> r.beforePath() == null ? "" : r.beforePath())
                .thenComparing(r -> r.afterPath() == null ? "" : r.afterPath()));

        return new ModuleGraphComparison(
                sourceFile,
                beforeStatus,
                afterStatus,
                added,
                removed,
                versionChanges,
                relationshipChanges,
                addedConflicts,
                removedConflicts,
                beforeUnresolved,
                afterUnresolved
        );
    }

    private Map<String, DependencyNodeInfo> indexNodesByArtifactKey(ModuleDependencyGraph graph) {
        Map<String, DependencyNodeInfo> map = new TreeMap<>();
        if (graph == null) {
            return map;
        }
        for (DependencyNodeInfo node : graph.nodes()) {
            map.put(artifactKey(node), node);
        }
        return map;
    }

    private Map<String, DependencyConflictInfo> indexConflicts(ModuleDependencyGraph graph) {
        Map<String, DependencyConflictInfo> map = new TreeMap<>();
        if (graph == null) {
            return map;
        }
        for (DependencyConflictInfo conflict : graph.conflicts()) {
            String key = conflict.artifactKey() + "|" + conflict.selectedVersion()
                    + "|" + conflict.omittedVersion();
            map.putIfAbsent(key, conflict);
        }
        return map;
    }

    private Set<String> extractNormalizedParentEdges(DependencyNodeInfo node) {
        Set<String> parents = new TreeSet<>();
        for (List<String> path : node.paths()) {
            if (path.size() >= 2) {
                parents.add(stripVersion(path.get(path.size() - 2)));
            }
        }
        return parents;
    }

    private String stripVersion(String nodeId) {
        int lastColon = nodeId.lastIndexOf(':');
        return lastColon > 0 ? nodeId.substring(0, lastColon) : nodeId;
    }

    private String firstPathString(DependencyNodeInfo node) {
        if (node.paths().isEmpty()) {
            return node.nodeId();
        }
        return String.join(" -> ", node.paths().get(0));
    }

    private String artifactKey(DependencyNodeInfo node) {
        if (node.classifier() == null || node.classifier().isBlank()) {
            return node.groupId() + ":" + node.artifactId() + ":" + node.type();
        }
        return node.groupId() + ":" + node.artifactId() + ":" + node.type() + ":" + node.classifier();
    }
}
