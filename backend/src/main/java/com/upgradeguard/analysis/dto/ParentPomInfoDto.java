package com.upgradeguard.analysis.dto;

/**
 * Summary of a Maven {@code <parent>} declaration found in a discovered POM.
 */
public record ParentPomInfoDto(
        String sourceFile,
        String groupId,
        String artifactId,
        String version,
        String relativePath
) {
}
