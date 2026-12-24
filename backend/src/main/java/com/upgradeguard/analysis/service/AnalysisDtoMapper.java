package com.upgradeguard.analysis.service;

import com.upgradeguard.analysis.dto.BuildContextDto;
import com.upgradeguard.analysis.dto.ContextComparisonDto;
import com.upgradeguard.analysis.dto.ContextGraphDto;
import com.upgradeguard.dependency.discovery.MavenBuildContext;
import com.upgradeguard.dependency.graph.ContextDependencyGraphResult;
import com.upgradeguard.dependency.graph.DependencyConflictInfo;
import com.upgradeguard.dependency.graph.DependencyNodeInfo;
import com.upgradeguard.dependency.graph.ModuleDependencyGraph;
import com.upgradeguard.dependency.graph.UnresolvedArtifactInfo;
import com.upgradeguard.dependency.upgrade.ContextUpgradeComparisonResult;
import com.upgradeguard.dependency.upgrade.ModuleGraphComparison;
import com.upgradeguard.dependency.upgrade.RelationshipChange;
import com.upgradeguard.dependency.upgrade.VersionChange;
import org.apache.maven.artifact.versioning.DefaultArtifactVersion;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * Pure DTO mapper converting internal engine results into frontend-safe DTOs.
 */
@Component
public class AnalysisDtoMapper {

    public BuildContextDto toBuildContextDto(MavenBuildContext ctx) {
        return new BuildContextDto(
                ctx.contextId(),
                ctx.jdkVersion(),
                ctx.osName(),
                ctx.osFamily(),
                ctx.osArch(),
                ctx.osVersion(),
                ctx.systemProperties(),
                ctx.userProperties(),
                ctx.explicitlyActiveProfiles(),
                ctx.explicitlyInactiveProfiles(),
                ctx.activeProfiles(),
                ctx.deactivatedProfiles(),
                ctx.origin()
        );
    }

    public ContextGraphDto toContextGraphDto(ContextDependencyGraphResult result) {
        return new ContextGraphDto(
                result.contextId(),
                result.status(),
                result.effectiveModelStatus(),
                result.activeProfileIds(),
                result.moduleGraphs(),
                result.diagnostics(),
                result.failureReason()
        );
    }

    public ContextComparisonDto toComparisonDto(
            ContextUpgradeComparisonResult comparison,
            ContextDependencyGraphResult beforeGraph
    ) {
        List<DependencyNodeInfo> added = new ArrayList<>();
        List<DependencyNodeInfo> removed = new ArrayList<>();
        List<VersionChange> upgraded = new ArrayList<>();
        List<VersionChange> downgraded = new ArrayList<>();
        List<VersionChange> otherChanges = new ArrayList<>();
        List<RelationshipChange> relationshipChanges = new ArrayList<>();
        List<DependencyConflictInfo> potentialConflicts = new ArrayList<>();
        List<DependencyConflictInfo> resolvedConflicts = new ArrayList<>();
        List<UnresolvedArtifactInfo> beforeUnresolved = new ArrayList<>();
        List<UnresolvedArtifactInfo> afterUnresolved = new ArrayList<>();

        Set<String> changedArtifactKeys = new LinkedHashSet<>();

        for (ModuleGraphComparison module : comparison.moduleComparisons()) {
            added.addAll(module.addedDependencies());
            removed.addAll(module.removedDependencies());
            relationshipChanges.addAll(module.relationshipChanges());
            potentialConflicts.addAll(module.addedConflicts());
            resolvedConflicts.addAll(module.removedConflicts());
            beforeUnresolved.addAll(module.beforeUnresolvedArtifacts());
            afterUnresolved.addAll(module.afterUnresolvedArtifacts());

            for (DependencyNodeInfo n : module.addedDependencies()) {
                changedArtifactKeys.add(artifactKey(n));
            }
            for (DependencyNodeInfo n : module.removedDependencies()) {
                changedArtifactKeys.add(artifactKey(n));
            }

            for (VersionChange vc : module.versionChanges()) {
                changedArtifactKeys.add(vc.artifactKey());
                if (Objects.equals(vc.beforeVersion(), vc.afterVersion())) {
                    otherChanges.add(vc);
                } else {
                    int cmp = compareVersions(vc.beforeVersion(), vc.afterVersion());
                    if (cmp < 0) {
                        upgraded.add(vc);
                    } else if (cmp > 0) {
                        downgraded.add(vc);
                    } else {
                        otherChanges.add(vc);
                    }
                }
            }
        }

        Set<String> unchanged = new TreeSet<>();
        if (beforeGraph != null) {
            for (ModuleDependencyGraph mg : beforeGraph.moduleGraphs()) {
                for (DependencyNodeInfo node : mg.nodes()) {
                    if (!changedArtifactKeys.contains(artifactKey(node))) {
                        unchanged.add(node.nodeId());
                    }
                }
            }
        }

        return new ContextComparisonDto(
                comparison.contextId(),
                comparison.activeProfileIds(),
                comparison.beforeStatus(),
                comparison.afterStatus(),
                comparison.appliedModifications(),
                added,
                removed,
                upgraded,
                downgraded,
                otherChanges,
                List.copyOf(unchanged),
                relationshipChanges,
                potentialConflicts,
                resolvedConflicts,
                beforeUnresolved,
                afterUnresolved,
                comparison.hasGraphChanges(),
                comparison.hasPotentialConflicts(),
                comparison.hasResolutionFailures(),
                comparison.failureSummary()
        );
    }

    private int compareVersions(String before, String after) {
        if (before == null || after == null) {
            return 0;
        }
        return new DefaultArtifactVersion(before).compareTo(new DefaultArtifactVersion(after));
    }

    private String artifactKey(DependencyNodeInfo node) {
        if (node.classifier() == null || node.classifier().isBlank()) {
            return node.groupId() + ":" + node.artifactId() + ":" + node.type();
        }
        return node.groupId() + ":" + node.artifactId() + ":" + node.type() + ":" + node.classifier();
    }
}
