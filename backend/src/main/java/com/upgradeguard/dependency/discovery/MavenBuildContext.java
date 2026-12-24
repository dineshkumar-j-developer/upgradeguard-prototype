package com.upgradeguard.dependency.discovery;

import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Represents a Maven build environment and, when generated via
 * {@link MavenBuildContextGenerator}, its evaluated profile state and provenance.
 *
 * <p>{@code systemProperties} represent JVM/environment properties (such as
 * {@code java.version}, {@code os.name}, {@code os.arch}, {@code os.version}),
 * while {@code userProperties} represent Maven CLI properties ({@code -Dkey=value}).
 * Matching Maven semantics, user properties take precedence over system properties.
 *
 * <p>The 9-argument and 13-argument constructors are preserved for backward
 * compatibility with existing callers and tests.
 */
public record MavenBuildContext(
        String contextId,
        String jdkVersion,
        String osName,
        String osFamily,
        String osArch,
        String osVersion,
        Map<String, String> systemProperties,
        Map<String, String> userProperties,
        Path projectDirectory,
        Set<String> explicitlyActiveProfiles,
        Set<String> explicitlyInactiveProfiles,
        Set<String> activeProfiles,
        Set<String> deactivatedProfiles,
        String origin
) {
    public MavenBuildContext {
        systemProperties = copyImmutableMap(systemProperties);
        userProperties = copyImmutableMap(userProperties);
        explicitlyActiveProfiles = copyImmutableSet(explicitlyActiveProfiles);
        explicitlyInactiveProfiles = copyImmutableSet(explicitlyInactiveProfiles);
        activeProfiles = copyImmutableSet(activeProfiles);
        deactivatedProfiles = copyImmutableSet(deactivatedProfiles);
    }

    public MavenBuildContext(
            String contextId,
            String jdkVersion,
            String osName,
            String osFamily,
            String osArch,
            String osVersion,
            Map<String, String> systemProperties,
            Path projectDirectory,
            Set<String> explicitlyActiveProfiles,
            Set<String> explicitlyInactiveProfiles,
            Set<String> activeProfiles,
            Set<String> deactivatedProfiles,
            String origin
    ) {
        this(
                contextId,
                jdkVersion,
                osName,
                osFamily,
                osArch,
                osVersion,
                systemProperties,
                Map.of(),
                projectDirectory,
                explicitlyActiveProfiles,
                explicitlyInactiveProfiles,
                activeProfiles,
                deactivatedProfiles,
                origin
        );
    }

    public MavenBuildContext(
            String jdkVersion,
            String osName,
            String osFamily,
            String osArch,
            String osVersion,
            Map<String, String> systemProperties,
            Path projectDirectory,
            Set<String> explicitlyActiveProfiles,
            Set<String> explicitlyInactiveProfiles
    ) {
        this(
                null,
                jdkVersion,
                osName,
                osFamily,
                osArch,
                osVersion,
                systemProperties,
                Map.of(),
                projectDirectory,
                explicitlyActiveProfiles,
                explicitlyInactiveProfiles,
                Set.of(),
                Set.of(),
                null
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
