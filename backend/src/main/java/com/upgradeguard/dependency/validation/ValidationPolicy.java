package com.upgradeguard.dependency.validation;

/**
 * Configurable policy governing isolated representative-context Maven validation.
 */
public record ValidationPolicy(
        boolean enabled,
        boolean dockerEnabled,
        boolean simulateWhenUnavailable,
        ValidationGoal goal,
        int timeoutSeconds,
        String memoryLimit,
        String cpuLimit,
        boolean networkIsolated
) {
    public ValidationPolicy {
        goal = goal == null ? ValidationGoal.TEST : goal;
        if (timeoutSeconds < 5 || timeoutSeconds > 600) {
            throw new IllegalArgumentException("timeoutSeconds must be between 5 and 600");
        }
        memoryLimit = (memoryLimit == null || memoryLimit.isBlank()) ? "1024m" : memoryLimit.trim();
        cpuLimit = (cpuLimit == null || cpuLimit.isBlank()) ? "1.0" : cpuLimit.trim();
    }

    public static ValidationPolicy defaultPolicy() {
        return new ValidationPolicy(
                true,
                true,
                false,
                ValidationGoal.TEST,
                120,
                "1024m",
                "1.0",
                true
        );
    }
}
