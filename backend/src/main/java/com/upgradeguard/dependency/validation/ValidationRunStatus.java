package com.upgradeguard.dependency.validation;

/**
 * Execution lifecycle status for a validation run.
 */
public enum ValidationRunStatus {
    QUEUED,
    RUNNING,
    CANCELLATION_REQUESTED,
    CANCELLED,
    PASS,
    FAIL,
    TIMEOUT,
    ERROR;

    public boolean isActive() {
        return this == QUEUED || this == RUNNING || this == CANCELLATION_REQUESTED;
    }

    public boolean isTerminal() {
        return !isActive();
    }
}
