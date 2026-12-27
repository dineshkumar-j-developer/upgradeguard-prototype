package com.upgradeguard.dependency.validation;

import java.time.Instant;

/**
 * Records a transition to a validation execution stage with its timestamp.
 */
public record StageTransition(
        ValidationExecutionStage stage,
        Instant timestamp
) {
}
