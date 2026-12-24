package com.upgradeguard.analysis.dto;

import java.util.Map;
import java.util.Set;

/**
 * Explicit supported environment entry sent by the frontend when generating
 * Maven build contexts.
 */
public record SupportedEnvironmentDto(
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
}
