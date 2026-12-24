package com.upgradeguard.dependency.discovery;

import java.util.List;

/**
 * Bundles the Checkpoint 2 {@link ContextEffectiveModelResult} together with
 * detailed {@link EffectivePomModel} snapshots for Maven Resolver consumption.
 */
public record ContextEffectiveModelBundle(
        ContextEffectiveModelResult result,
        List<EffectivePomModel> effectivePoms
) {
    public ContextEffectiveModelBundle {
        effectivePoms = effectivePoms == null ? List.of() : List.copyOf(effectivePoms);
    }
}
