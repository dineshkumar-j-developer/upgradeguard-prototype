package com.upgradeguard.dependency.discovery;

/**
 * Status of building an effective Maven model for a specific build context.
 */
public enum EffectiveModelStatus {
    /** Every relevant POM produced a complete effective Maven model. */
    SUCCESS,
    /** At least one POM yielded a partial model or failed while others succeeded. */
    PARTIAL,
    /** No usable effective Maven model could be built for this context. */
    FAILED
}
