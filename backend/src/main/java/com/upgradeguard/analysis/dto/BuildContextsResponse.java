package com.upgradeguard.analysis.dto;

import com.upgradeguard.dependency.discovery.MavenProfileDefinition;

import java.util.List;
import java.util.Map;

public record BuildContextsResponse(
        String projectId,
        List<BuildContextDto> contexts,
        Map<String, List<MavenProfileDefinition>> activeProfileDefinitionsByContextId,
        int requestedEnvironmentCount,
        int uniqueContextCount,
        int duplicateCount,
        List<String> notes
) {
}
