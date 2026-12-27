package com.upgradeguard.dependency.validation;

/**
 * Fine-grained execution stage for a validation context run.
 */
public enum ValidationExecutionStage {
    QUEUED,
    PREPARING,
    SOURCE_PREPARATION,
    DOCKER_STARTING,
    DEPENDENCY_RESOLUTION,
    COMPILING,
    RUNNING_TESTS,
    COLLECTING_RESULTS,
    COMPLETED
}
