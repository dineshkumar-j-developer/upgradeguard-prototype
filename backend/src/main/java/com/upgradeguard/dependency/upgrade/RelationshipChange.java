package com.upgradeguard.dependency.upgrade;

/**
 * Records a change in dependency relationships between the before and after graphs
 * (edge added/removed, parent changed, depth changed, scope changed, or conflict
 * outcome changed).
 */
public record RelationshipChange(
        String artifactKey,
        String changeType,
        String detail,
        String beforePath,
        String afterPath
) {
}
