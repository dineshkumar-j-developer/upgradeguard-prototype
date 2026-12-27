package com.upgradeguard.analysis.dto;

import jakarta.validation.constraints.Min;

/**
 * Request to run representative-context Maven validation.
 * Only allow-listed Maven goals ({@code validate}, {@code compile},
 * {@code test}, {@code verify}) are accepted; arbitrary commands are rejected.
 *
 * <p>Timeout semantics:
 * <ul>
 *   <li>If {@code unlimitedTimeout} is {@code true}, no artificial timeout is applied.</li>
 *   <li>If {@code timeoutSeconds} is provided (positive integer), that duration is enforced.</li>
 *   <li>If neither is provided, the default 600-second timeout is applied.</li>
 * </ul>
 */
public record ValidationRequest(
        String goal,

        @Min(value = 1, message = "timeoutSeconds must be a positive integer")
        Integer timeoutSeconds,

        Boolean unlimitedTimeout,

        Boolean simulateWhenUnavailable,
        Boolean networkIsolated
) {
    /**
     * Backward-compatible constructor without {@code unlimitedTimeout}.
     */
    public ValidationRequest(
            String goal,
            Integer timeoutSeconds,
            Boolean simulateWhenUnavailable,
            Boolean networkIsolated
    ) {
        this(goal, timeoutSeconds, null, simulateWhenUnavailable, networkIsolated);
    }
}
