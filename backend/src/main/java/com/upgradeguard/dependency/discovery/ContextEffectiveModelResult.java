package com.upgradeguard.dependency.discovery;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Context-specific effective Maven model output.
 *
 * <p>This represents the <em>effective Maven model</em> (declared, inherited,
 * and profile-contributed dependencies, managed dependencies, imported BOMs,
 * and effective POM properties). It is <strong>not</strong> a resolved
 * transitive dependency graph.
 */
public record ContextEffectiveModelResult(
        String contextId,
        MavenBuildContext context,
        EffectiveModelStatus status,
        List<DependencyDeclaration> dependencies,
        List<ManagedDependency> managedDependencies,
        List<ImportedBom> importedBoms,
        List<DiscoveryDiagnostic> diagnostics,
        Set<String> activeProfileIds,
        Map<String, List<String>> activeProfileIdsByPom,
        Map<String, Map<String, String>> effectivePropertiesByPom,
        String failureReason
) {
    public ContextEffectiveModelResult {
        dependencies = dependencies == null ? List.of() : List.copyOf(dependencies);
        managedDependencies = managedDependencies == null ? List.of() : List.copyOf(managedDependencies);
        importedBoms = importedBoms == null ? List.of() : List.copyOf(importedBoms);
        diagnostics = diagnostics == null ? List.of() : List.copyOf(diagnostics);
        activeProfileIds = activeProfileIds == null
                ? Set.of()
                : Collections.unmodifiableSet(new TreeSet<>(activeProfileIds));

        Map<String, List<String>> profilesCopy = new LinkedHashMap<>();
        if (activeProfileIdsByPom != null) {
            for (Map.Entry<String, List<String>> entry : activeProfileIdsByPom.entrySet()) {
                profilesCopy.put(entry.getKey(), List.copyOf(entry.getValue()));
            }
        }
        activeProfileIdsByPom = Collections.unmodifiableMap(profilesCopy);

        Map<String, Map<String, String>> propsCopy = new LinkedHashMap<>();
        if (effectivePropertiesByPom != null) {
            for (Map.Entry<String, Map<String, String>> entry : effectivePropertiesByPom.entrySet()) {
                propsCopy.put(entry.getKey(), Collections.unmodifiableMap(new LinkedHashMap<>(entry.getValue())));
            }
        }
        effectivePropertiesByPom = Collections.unmodifiableMap(propsCopy);
    }
}
