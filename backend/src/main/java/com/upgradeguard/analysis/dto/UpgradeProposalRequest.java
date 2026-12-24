package com.upgradeguard.analysis.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

import java.util.List;

/**
 * Request to run a before/after dependency upgrade analysis across previously
 * generated build contexts for a project.
 */
public record UpgradeProposalRequest(
        @NotBlank(message = "groupId is required")
        @Pattern(regexp = "[A-Za-z0-9_.-]+", message = "groupId contains invalid Maven coordinate characters")
        String groupId,

        @NotBlank(message = "artifactId is required")
        @Pattern(regexp = "[A-Za-z0-9_.-]+", message = "artifactId contains invalid Maven coordinate characters")
        String artifactId,

        String currentVersion,

        @NotBlank(message = "proposedVersion is required")
        @Pattern(regexp = "[A-Za-z0-9_.+-]+", message = "proposedVersion contains invalid version characters")
        String proposedVersion,

        String type,
        String classifier,
        List<String> contextIds,
        Boolean mavenCentralEnabled,
        Boolean allowPomRepositories,
        Boolean offline
) {
}
