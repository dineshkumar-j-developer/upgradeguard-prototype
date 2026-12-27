package com.upgradeguard.dependency.validation;

/**
 * Outcome of a Maven validation run.
 */
public enum ValidationBuildOutcome {
    SUCCESS,
    FAILURE,
    TIMEOUT,
    RESOURCE_EXHAUSTED,
    ERROR,
    CANCELLED,
    NOT_APPLICABLE
}
