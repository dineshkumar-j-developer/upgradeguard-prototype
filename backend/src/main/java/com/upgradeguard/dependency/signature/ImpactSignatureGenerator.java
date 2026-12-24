package com.upgradeguard.dependency.signature;

import com.upgradeguard.dependency.graph.DependencyConflictInfo;
import com.upgradeguard.dependency.graph.DependencyNodeInfo;
import com.upgradeguard.dependency.graph.UnresolvedArtifactInfo;
import com.upgradeguard.dependency.upgrade.ContextUpgradeComparisonResult;
import com.upgradeguard.dependency.upgrade.ModuleGraphComparison;
import com.upgradeguard.dependency.upgrade.RelationshipChange;
import com.upgradeguard.dependency.upgrade.VersionChange;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * Generates deterministic SHA-256 impact signatures from
 * {@link ContextUpgradeComparisonResult} records.
 */
@Component
public class ImpactSignatureGenerator {

    public static final String EQUIVALENCE_SCOPE =
            "Equivalent only with respect to captured dependency-graph impact dimensions "
                    + "(resolution statuses, unresolved artifacts, added/removed dependencies, "
                    + "version/scope/directness changes, relationship changes, and mediation conflicts). "
                    + "Does NOT establish complete compiler, plugin, OS-native, or runtime equivalence.";

    private final ObjectMapper objectMapper = new ObjectMapper();

    public ImpactSignature generate(ContextUpgradeComparisonResult comparison) {
        Objects.requireNonNull(comparison, "comparison must not be null");

        Set<String> unresolvedBefore = new TreeSet<>();
        Set<String> unresolvedAfter = new TreeSet<>();
        Set<String> addedDeps = new TreeSet<>();
        Set<String> removedDeps = new TreeSet<>();
        Set<String> versionChanges = new TreeSet<>();
        Set<String> relationshipChanges = new TreeSet<>();
        Set<String> addedConflicts = new TreeSet<>();
        Set<String> removedConflicts = new TreeSet<>();

        for (ModuleGraphComparison module : comparison.moduleComparisons()) {
            String moduleId = module.sourceFile();

            for (UnresolvedArtifactInfo u : module.beforeUnresolvedArtifacts()) {
                unresolvedBefore.add(moduleId + "|" + u.coordinate() + "|" + safe(u.reason()));
            }
            for (UnresolvedArtifactInfo u : module.afterUnresolvedArtifacts()) {
                unresolvedAfter.add(moduleId + "|" + u.coordinate() + "|" + safe(u.reason()));
            }
            for (DependencyNodeInfo node : module.addedDependencies()) {
                addedDeps.add(moduleId + "|" + node.nodeId() + "|scope=" + node.scope()
                        + "|optional=" + node.optional() + "|direct=" + node.direct());
            }
            for (DependencyNodeInfo node : module.removedDependencies()) {
                removedDeps.add(moduleId + "|" + node.nodeId() + "|scope=" + node.scope()
                        + "|optional=" + node.optional() + "|direct=" + node.direct());
            }
            for (VersionChange vc : module.versionChanges()) {
                versionChanges.add(moduleId + "|" + vc.artifactKey()
                        + "|v:" + safe(vc.beforeVersion()) + "->" + safe(vc.afterVersion())
                        + "|s:" + safe(vc.beforeScope()) + "->" + safe(vc.afterScope())
                        + "|d:" + vc.beforeDirect() + "->" + vc.afterDirect());
            }
            for (RelationshipChange rc : module.relationshipChanges()) {
                relationshipChanges.add(moduleId + "|" + rc.changeType() + "|" + rc.artifactKey()
                        + "|" + safe(rc.beforePath()) + "->" + safe(rc.afterPath()));
            }
            for (DependencyConflictInfo c : module.addedConflicts()) {
                addedConflicts.add(moduleId + "|" + c.artifactKey()
                        + "|selected=" + safe(c.selectedVersion())
                        + "|omitted=" + safe(c.omittedVersion()));
            }
            for (DependencyConflictInfo c : module.removedConflicts()) {
                removedConflicts.add(moduleId + "|" + c.artifactKey()
                        + "|selected=" + safe(c.selectedVersion())
                        + "|omitted=" + safe(c.omittedVersion()));
            }
        }

        ImpactSignaturePayload payload = new ImpactSignaturePayload(
                comparison.beforeStatus(),
                comparison.afterStatus(),
                comparison.hasResolutionFailures(),
                List.copyOf(unresolvedBefore),
                List.copyOf(unresolvedAfter),
                List.copyOf(addedDeps),
                List.copyOf(removedDeps),
                List.copyOf(versionChanges),
                List.copyOf(relationshipChanges),
                List.copyOf(addedConflicts),
                List.copyOf(removedConflicts)
        );

        String canonicalJson = serializeCanonical(payload);
        String hash = sha256Hex(canonicalJson);

        return new ImpactSignature(
                comparison.contextId(),
                hash,
                canonicalJson,
                payload,
                EQUIVALENCE_SCOPE
        );
    }

    public List<ImpactSignature> generateAll(List<ContextUpgradeComparisonResult> comparisons) {
        Objects.requireNonNull(comparisons, "comparisons must not be null");
        return comparisons.stream()
                .map(this::generate)
                .toList();
    }

    private String serializeCanonical(ImpactSignaturePayload payload) {
        return objectMapper.writeValueAsString(payload);
    }

    private String sha256Hex(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hashBytes = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hashBytes);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 algorithm not available", e);
        }
    }

    private String safe(String value) {
        return value == null ? "" : value;
    }
}
