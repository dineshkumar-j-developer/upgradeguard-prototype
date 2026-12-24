package com.upgradeguard.dependency.discovery;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Generates {@link MavenBuildContext} instances exclusively from an explicitly
 * supplied supported-environment matrix.
 *
 * <p>This component never assumes default environments and never computes a
 * Cartesian product across discovered profile conditions.
 */
@Component
public class MavenBuildContextGenerator {

    private static final List<String> KNOWN_OS_FAMILIES = List.of(
            "windows", "mac", "unix", "dos", "os/2", "netware",
            "tandem", "openvms", "z/os", "os/400", "os/390"
    );

    private final MavenProfileActivationEvaluator activationEvaluator;

    public MavenBuildContextGenerator(MavenProfileActivationEvaluator activationEvaluator) {
        this.activationEvaluator = Objects.requireNonNull(
                activationEvaluator,
                "activationEvaluator must not be null"
        );
    }

    public BuildContextGenerationResult generate(
            List<MavenProfileDefinition> discoveredProfiles,
            BuildContextGenerationRequest request
    ) {
        if (request == null || request.environments().isEmpty()) {
            throw new IllegalArgumentException(
                    "An explicit supported-environment matrix with at least one environment is required."
            );
        }

        List<MavenProfileDefinition> profiles = discoveredProfiles == null
                ? List.of()
                : List.copyOf(discoveredProfiles);

        List<MavenBuildContext> contexts = new ArrayList<>();
        Map<String, List<MavenProfileDefinition>> activeDefinitionsByContextId =
                new LinkedHashMap<>();
        Set<String> seenKeys = new HashSet<>();
        Set<String> usedContextIds = new HashSet<>();
        List<String> notes = new ArrayList<>();
        int duplicateCount = 0;

        for (int i = 0; i < request.environments().size(); i++) {
            SupportedEnvironment env = request.environments().get(i);
            if (env == null) {
                throw new IllegalArgumentException(
                        "Environment entry at index " + i + " must not be null."
                );
            }

            String jdkVersion = normalizeBlank(env.jdkVersion());
            String osName = normalizeBlank(env.osName());
            String osArch = normalizeBlank(env.osArch());
            String osVersion = normalizeBlank(env.osVersion());
            String osFamily = normalizeBlank(env.osFamily());
            if (osFamily == null && osName != null) {
                osFamily = deriveOsFamily(osName);
            }

            Map<String, String> normalizedSystemProperties = buildNormalizedSystemProperties(
                    env.systemProperties(),
                    jdkVersion,
                    osName,
                    osArch,
                    osVersion
            );
            Map<String, String> normalizedUserProperties =
                    Collections.unmodifiableMap(new TreeMap<>(env.userProperties()));

            Set<String> explicitlyActive = mergeSorted(
                    request.globalActiveProfiles(),
                    env.explicitlyActiveProfiles()
            );
            Set<String> explicitlyInactive = mergeSorted(
                    request.globalInactiveProfiles(),
                    env.explicitlyInactiveProfiles()
            );

            String dedupKey = buildDeduplicationKey(
                    jdkVersion,
                    osName,
                    osFamily,
                    osArch,
                    osVersion,
                    normalizedSystemProperties,
                    normalizedUserProperties,
                    explicitlyActive,
                    explicitlyInactive
            );

            if (!seenKeys.add(dedupKey)) {
                duplicateCount++;
                String label = env.environmentId() != null && !env.environmentId().isBlank()
                        ? env.environmentId()
                        : "index-" + i;
                notes.add("Skipped duplicate environment entry: " + label);
                continue;
            }

            MavenBuildContext evaluationContext = new MavenBuildContext(
                    null,
                    jdkVersion,
                    osName,
                    osFamily,
                    osArch,
                    osVersion,
                    normalizedSystemProperties,
                    normalizedUserProperties,
                    request.projectDirectory(),
                    explicitlyActive,
                    explicitlyInactive,
                    Set.of(),
                    Set.of(),
                    null
            );

            Set<MavenProfileDefinition> activeDefinitions =
                    activationEvaluator.evaluate(profiles, evaluationContext);

            List<MavenProfileDefinition> sortedActiveDefinitions = activeDefinitions.stream()
                    .sorted(Comparator
                            .comparing(MavenProfileDefinition::sourceFile)
                            .thenComparing(MavenProfileDefinition::profileId))
                    .toList();

            Set<String> activeProfileIds = new TreeSet<>();
            for (MavenProfileDefinition definition : sortedActiveDefinitions) {
                activeProfileIds.add(definition.profileId());
            }

            String contextId = resolveContextId(env.environmentId(), i + 1, usedContextIds);
            String origin = buildOrigin(
                    env,
                    normalizedSystemProperties,
                    normalizedUserProperties,
                    explicitlyActive,
                    explicitlyInactive
            );

            MavenBuildContext generatedContext = new MavenBuildContext(
                    contextId,
                    jdkVersion,
                    osName,
                    osFamily,
                    osArch,
                    osVersion,
                    normalizedSystemProperties,
                    normalizedUserProperties,
                    request.projectDirectory(),
                    explicitlyActive,
                    explicitlyInactive,
                    activeProfileIds,
                    explicitlyInactive,
                    origin
            );

            contexts.add(generatedContext);
            activeDefinitionsByContextId.put(contextId, sortedActiveDefinitions);
        }

        if (profiles.isEmpty()) {
            notes.add("No Maven profiles were discovered; contexts reflect supplied environments only.");
        }

        return new BuildContextGenerationResult(
                contexts,
                activeDefinitionsByContextId,
                request.environments().size(),
                contexts.size(),
                duplicateCount,
                notes
        );
    }

    private Map<String, String> buildNormalizedSystemProperties(
            Map<String, String> suppliedProperties,
            String jdkVersion,
            String osName,
            String osArch,
            String osVersion
    ) {
        Map<String, String> sorted = new TreeMap<>(suppliedProperties);
        putIfAbsentAndNotNull(sorted, "java.version", jdkVersion);
        putIfAbsentAndNotNull(sorted, "os.name", osName);
        putIfAbsentAndNotNull(sorted, "os.arch", osArch);
        putIfAbsentAndNotNull(sorted, "os.version", osVersion);
        return Collections.unmodifiableMap(sorted);
    }

    private void putIfAbsentAndNotNull(Map<String, String> map, String key, String value) {
        if (value != null && !map.containsKey(key)) {
            map.put(key, value);
        }
    }

    private Set<String> mergeSorted(Set<String> first, Set<String> second) {
        Set<String> merged = new TreeSet<>();
        addNonBlank(merged, first);
        addNonBlank(merged, second);
        return merged;
    }

    private void addNonBlank(Set<String> target, Set<String> source) {
        if (source == null) {
            return;
        }
        for (String value : source) {
            if (value != null && !value.isBlank()) {
                target.add(value.trim());
            }
        }
    }

    private String deriveOsFamily(String osName) {
        String lower = osName.toLowerCase(Locale.ENGLISH);
        for (String family : KNOWN_OS_FAMILIES) {
            if (MavenProfileActivationEvaluator.matchesTargetOsFamily(family, lower)) {
                return family;
            }
        }
        return null;
    }

    private String buildDeduplicationKey(
            String jdkVersion,
            String osName,
            String osFamily,
            String osArch,
            String osVersion,
            Map<String, String> systemProperties,
            Map<String, String> userProperties,
            Set<String> explicitlyActive,
            Set<String> explicitlyInactive
    ) {
        Map<String, String> canonicalProps = new TreeMap<>();
        for (Map.Entry<String, String> entry : systemProperties.entrySet()) {
            String key = entry.getKey();
            String value = entry.getValue();
            if ("os.name".equals(key) || "os.arch".equals(key) || "os.version".equals(key)) {
                canonicalProps.put(key, nullSafeLower(value));
            } else {
                canonicalProps.put(key, value);
            }
        }
        return String.join(
                "||",
                "jdk=" + nullSafe(jdkVersion),
                "osName=" + nullSafeLower(osName),
                "osFamily=" + nullSafeLower(osFamily),
                "osArch=" + nullSafeLower(osArch),
                "osVersion=" + nullSafeLower(osVersion),
                "sysProps=" + canonicalProps,
                "userProps=" + userProperties,
                "active=" + explicitlyActive,
                "inactive=" + explicitlyInactive
        );
    }

    private String resolveContextId(
            String requestedId,
            int sequenceNumber,
            Set<String> usedContextIds
    ) {
        String base = requestedId != null && !requestedId.isBlank()
                ? requestedId.trim()
                : String.format("ctx-%03d", sequenceNumber);

        String candidate = base;
        int suffix = 2;
        while (!usedContextIds.add(candidate)) {
            candidate = base + "-" + suffix;
            suffix++;
        }
        return candidate;
    }

    private String buildOrigin(
            SupportedEnvironment env,
            Map<String, String> normalizedSystemProperties,
            Map<String, String> normalizedUserProperties,
            Set<String> explicitlyActive,
            Set<String> explicitlyInactive
    ) {
        if (env.origin() != null && !env.origin().isBlank()) {
            return env.origin().trim();
        }
        StringBuilder origin = new StringBuilder("EXPLICIT_ENVIRONMENT_MATRIX");
        if (!explicitlyActive.isEmpty()) {
            origin.append("; activeOverrides=").append(explicitlyActive);
        }
        if (!explicitlyInactive.isEmpty()) {
            origin.append("; inactiveOverrides=").append(explicitlyInactive);
        }
        if (!normalizedSystemProperties.isEmpty()) {
            origin.append("; systemPropertyKeys=").append(normalizedSystemProperties.keySet());
        }
        if (!normalizedUserProperties.isEmpty()) {
            origin.append("; userPropertyKeys=").append(normalizedUserProperties.keySet());
        }
        return origin.toString();
    }

    private String normalizeBlank(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

    private String nullSafe(String value) {
        return value == null ? "" : value;
    }

    private String nullSafeLower(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ENGLISH);
    }
}
