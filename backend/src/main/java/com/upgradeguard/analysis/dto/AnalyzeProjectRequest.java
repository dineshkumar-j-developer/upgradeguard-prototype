package com.upgradeguard.analysis.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Request to discover and analyze a GitHub Maven repository.
 */
public record AnalyzeProjectRequest(
        @NotBlank(message = "repositoryUrl is required")
        @Size(max = 2048, message = "repositoryUrl cannot exceed 2048 characters")
        String repositoryUrl,

        @Size(max = 120, message = "name cannot exceed 120 characters")
        String name,

        @Size(max = 2000, message = "description cannot exceed 2000 characters")
        String description
) {
}
