package com.upgradeguard.analysis.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;

import java.util.List;
import java.util.Set;

/**
 * Request to generate build contexts strictly from an explicitly supplied
 * environment matrix. Empty or missing matrices are rejected with HTTP 400.
 */
public record GenerateContextsRequest(
        @NotEmpty(message = "At least one explicit supported environment must be supplied.")
        @Valid
        List<SupportedEnvironmentDto> environments,

        Set<String> globalActiveProfiles,
        Set<String> globalInactiveProfiles
) {
}
