package com.upgradeguard.dependency.upgrade;

/**
 * Records a single targeted modification (or unapplied finding) performed on a
 * copied Maven POM during isolated upgrade simulation.
 */
public record AppliedUpgradeModification(
        String sourceFile,
        UpgradeOriginType originType,
        String locationDetail,
        String propertyName,
        String previousValue,
        String newValue,
        boolean applied,
        String note
) {
}
