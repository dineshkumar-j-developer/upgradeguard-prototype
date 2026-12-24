package com.upgradeguard.dependency.discovery;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Explicit supported environment entry supplied by a caller when generating
 * Maven build contexts.
 */
public record SupportedEnvironment(
        String environmentId,
        String jdkVersion,
        String osName,
        String osFamily,
        String osArch,
        String osVersion,
        Map<String, String> systemProperties,
        Map<String, String> userProperties,
        Set<String> explicitlyActiveProfiles,
        Set<String> explicitlyInactiveProfiles,
        String origin
) {
    public SupportedEnvironment {
        systemProperties = copyImmutableMap(systemProperties);
        userProperties = copyImmutableMap(userProperties);
        explicitlyActiveProfiles = copyImmutableSet(explicitlyActiveProfiles);
        explicitlyInactiveProfiles = copyImmutableSet(explicitlyInactiveProfiles);
    }

    public SupportedEnvironment(
            String environmentId,
            String jdkVersion,
            String osName,
            String osFamily,
            String osArch,
            String osVersion,
            Map<String, String> systemProperties,
            Set<String> explicitlyActiveProfiles,
            Set<String> explicitlyInactiveProfiles,
            String origin
    ) {
        this(
                environmentId,
                jdkVersion,
                osName,
                osFamily,
                osArch,
                osVersion,
                systemProperties,
                Map.of(),
                explicitlyActiveProfiles,
                explicitlyInactiveProfiles,
                origin
        );
    }

    private static Map<String, String> copyImmutableMap(Map<String, String> values) {
        if (values == null || values.isEmpty()) {
            return Map.of();
        }
        return Collections.unmodifiableMap(new LinkedHashMap<>(values));
    }

    private static Set<String> copyImmutableSet(Set<String> values) {
        if (values == null || values.isEmpty()) {
            return Set.of();
        }
        return Collections.unmodifiableSet(new LinkedHashSet<>(values));
    }
}
