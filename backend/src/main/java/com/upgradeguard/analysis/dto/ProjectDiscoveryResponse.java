package com.upgradeguard.analysis.dto;

import com.upgradeguard.dependency.discovery.DependencyDeclaration;
import com.upgradeguard.dependency.discovery.DetectedDependencyFile;
import com.upgradeguard.dependency.discovery.DiscoveryDiagnostic;
import com.upgradeguard.dependency.discovery.ImportedBom;
import com.upgradeguard.dependency.discovery.ManagedDependency;
import com.upgradeguard.dependency.discovery.MavenProfileDefinition;

import java.time.Instant;
import java.util.List;

/**
 * Consolidated discovery response returned after submitting a GitHub repository.
 */
public record ProjectDiscoveryResponse(
        String projectId,
        String name,
        String description,
        String repositoryUrl,
        String owner,
        String repository,
        String defaultBranch,
        String commitSha,
        Instant analyzedAt,
        List<DetectedDependencyFile> detectedFiles,
        List<String> mavenPomFiles,
        List<ParentPomInfoDto> parentPoms,
        List<DependencyDeclaration> directDependencies,
        List<ManagedDependency> managedDependencies,
        List<ImportedBom> importedBoms,
        List<MavenProfileDefinition> profiles,
        List<DiscoveryDiagnostic> diagnostics
) {
}
