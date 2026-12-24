package com.upgradeguard.dependency.discovery;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Result of generating Maven build contexts from an explicit supported-environment matrix.
 */
public record BuildContextGenerationResult(
        List<MavenBuildContext> contexts,
        Map<String, List<MavenProfileDefinition>> activeProfileDefinitionsByContextId,
        int requestedEnvironmentCount,
        int uniqueContextCount,
        int duplicateCount,
        List<String> notes
) {
    public BuildContextGenerationResult {
        contexts = contexts == null ? List.of() : List.copyOf(contexts);

        Map<String, List<MavenProfileDefinition>> copy = new LinkedHashMap<>();
        if (activeProfileDefinitionsByContextId != null) {
            for (Map.Entry<String, List<MavenProfileDefinition>> entry :
                    activeProfileDefinitionsByContextId.entrySet()) {
                copy.put(entry.getKey(), List.copyOf(entry.getValue()));
            }
        }
        activeProfileDefinitionsByContextId = Collections.unmodifiableMap(copy);

        notes = notes == null ? List.of() : List.copyOf(notes);
    }
}
