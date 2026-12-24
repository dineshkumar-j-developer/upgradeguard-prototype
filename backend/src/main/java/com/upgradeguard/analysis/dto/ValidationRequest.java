package com.upgradeguard.analysis.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/**
 * Request to run representative-context Maven validation.
 * Only allow-listed Maven goals ({@code validate}, {@code compile},
 * {@code test}, {@code verify}) are accepted; arbitrary commands are rejected.
 */
public record ValidationRequest(
        String goal,

        @Min(value = 5, message = "timeoutSeconds must be at least 5")
        @Max(value = 600, message = "timeoutSeconds cannot exceed 600")
        Integer timeoutSeconds,

        Boolean simulateWhenUnavailable,
        Boolean networkIsolated
) {
}
