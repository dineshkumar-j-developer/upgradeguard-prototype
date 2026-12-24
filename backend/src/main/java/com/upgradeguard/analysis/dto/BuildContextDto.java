package com.upgradeguard.analysis.dto;

import java.util.Map;
import java.util.Set;

/**
 * JSON-friendly representation of a generated build context (omitting local
 * filesystem {@code Path} fields).
 */
public record BuildContextDto(
        String contextId,
        String jdkVersion,
        String osName,
        String osFamily,
        String osArch,
        String osVersion,
        Map<String, String> systemProperties,
        Map<String, String> userProperties,
        Set<String> explicitlyActiveProfiles,
        Set<String> explicitlyInactiveProfiles,
        Set<String> activeProfiles,
        Set<String> deactivatedProfiles,
        String origin
) {
}
