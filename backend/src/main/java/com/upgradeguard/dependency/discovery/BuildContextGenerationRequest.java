package com.upgradeguard.dependency.discovery;

import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Request to generate build contexts strictly from an explicitly supplied
 * supported-environment matrix.
 */
public record BuildContextGenerationRequest(
        List<SupportedEnvironment> environments,
        Set<String> globalActiveProfiles,
        Set<String> globalInactiveProfiles,
        Path projectDirectory
) {
    public BuildContextGenerationRequest {
        environments = environments == null ? List.of() : List.copyOf(environments);
        globalActiveProfiles = copyImmutableSet(globalActiveProfiles);
        globalInactiveProfiles = copyImmutableSet(globalInactiveProfiles);
    }

    private static Set<String> copyImmutableSet(Set<String> values) {
        if (values == null || values.isEmpty()) {
            return Set.of();
        }
        return Collections.unmodifiableSet(new LinkedHashSet<>(values));
    }
}
