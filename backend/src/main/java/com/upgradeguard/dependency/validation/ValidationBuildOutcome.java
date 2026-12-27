package com.upgradeguard.dependency.validation;

/**
 * Outcome of a Maven validation run.
 */
public enum ValidationBuildOutcome {
    SUCCESS,
    FAILURE,
    TIMEOUT,
    ERROR,
    CANCELLED,
    NOT_APPLICABLE
}
