package com.upgradeguard.dependency.upgrade;

/**
 * Indicates where a dependency version originated and where a proposed upgrade
 * was applied (or why it could not be applied in-place).
 */
public enum UpgradeOriginType {
    DIRECT_DEPENDENCY,
    PROFILE_DEPENDENCY,
    DEPENDENCY_MANAGEMENT,
    PROFILE_DEPENDENCY_MANAGEMENT,
    PROPERTY,
    PARENT_POM,
    IMPORTED_BOM,
    DEPENDENCY_MANAGEMENT_OVERRIDE,
    NOT_FOUND
}
