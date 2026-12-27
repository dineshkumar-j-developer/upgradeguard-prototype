package com.upgradeguard.dependency.validation;

/**
 * Configurable policy governing isolated representative-context Maven validation.
 *
 * <p>A {@code null} {@code timeoutSeconds} represents an unlimited timeout (no
 * artificial execution timeout is applied). When non-null, it must be a positive
 * integer number of seconds.
 */
public record ValidationPolicy(
        boolean enabled,
        boolean dockerEnabled,
        boolean simulateWhenUnavailable,
        ValidationGoal goal,
        Integer timeoutSeconds,
        String memoryLimit,
        String cpuLimit,
        boolean networkIsolated
) {
    public static final int DEFAULT_TIMEOUT_SECONDS = 600;

    public ValidationPolicy {
        goal = goal == null ? ValidationGoal.TEST : goal;
        if (timeoutSeconds != null && timeoutSeconds < 1) {
            throw new IllegalArgumentException("timeoutSeconds must be a positive integer or null for unlimited");
        }
        memoryLimit = (memoryLimit == null || memoryLimit.isBlank()) ? "1024m" : memoryLimit.trim();
        cpuLimit = (cpuLimit == null || cpuLimit.isBlank()) ? "1.0" : cpuLimit.trim();
    }

    public boolean unlimitedTimeout() {
        return timeoutSeconds == null;
    }

    public static ValidationPolicy defaultPolicy() {
        return new ValidationPolicy(
                true,
                true,
                false,
                ValidationGoal.TEST,
                DEFAULT_TIMEOUT_SECONDS,
                "1024m",
                "1.0",
                true
        );
    }
}
