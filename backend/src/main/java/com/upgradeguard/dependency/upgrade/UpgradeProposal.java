package com.upgradeguard.dependency.upgrade;

/**
 * Describes a proposed dependency version upgrade to evaluate across build contexts.
 */
public record UpgradeProposal(
        String groupId,
        String artifactId,
        String currentVersion,
        String proposedVersion,
        String type,
        String classifier
) {
    public UpgradeProposal {
        if (groupId == null || groupId.isBlank()) {
            throw new IllegalArgumentException("groupId must not be blank");
        }
        if (artifactId == null || artifactId.isBlank()) {
            throw new IllegalArgumentException("artifactId must not be blank");
        }
        if (proposedVersion == null || proposedVersion.isBlank()) {
            throw new IllegalArgumentException("proposedVersion must not be blank");
        }
        groupId = groupId.trim();
        artifactId = artifactId.trim();
        currentVersion = (currentVersion == null || currentVersion.isBlank()) ? null : currentVersion.trim();
        proposedVersion = proposedVersion.trim();
        type = (type == null || type.isBlank()) ? "jar" : type.trim();
        classifier = classifier == null ? "" : classifier.trim();
    }

    public UpgradeProposal(
            String groupId,
            String artifactId,
            String currentVersion,
            String proposedVersion
    ) {
        this(groupId, artifactId, currentVersion, proposedVersion, "jar", "");
    }
}
