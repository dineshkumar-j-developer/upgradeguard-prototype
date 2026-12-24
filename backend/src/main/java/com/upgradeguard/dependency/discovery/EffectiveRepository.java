package com.upgradeguard.dependency.discovery;

/**
 * Maven repository declared in an effective POM model.
 */
public record EffectiveRepository(
        String id,
        String url,
        String layout,
        boolean releasesEnabled,
        boolean snapshotsEnabled
) {
    public EffectiveRepository {
        layout = (layout == null || layout.isBlank()) ? "default" : layout;
    }
}
