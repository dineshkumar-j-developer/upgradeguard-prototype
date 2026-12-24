package com.upgradeguard.dependency.upgrade;

import com.upgradeguard.dependency.discovery.BuildFileContent;

import java.util.List;

/**
 * Result of applying an {@link UpgradeProposal} to an isolated in-memory copy
 * of the project's Maven build files.
 */
public record UpgradeApplicationResult(
        List<BuildFileContent> modifiedBuildFiles,
        List<AppliedUpgradeModification> modifications,
        int appliedCount,
        List<String> notes
) {
    public UpgradeApplicationResult {
        modifiedBuildFiles = modifiedBuildFiles == null ? List.of() : List.copyOf(modifiedBuildFiles);
        modifications = modifications == null ? List.of() : List.copyOf(modifications);
        notes = notes == null ? List.of() : List.copyOf(notes);
    }
}
