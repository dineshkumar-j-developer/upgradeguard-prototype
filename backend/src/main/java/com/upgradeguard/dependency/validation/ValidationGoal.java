package com.upgradeguard.dependency.validation;

/**
 * Strict allow-list of Maven lifecycle goals permitted for validation.
 * Arbitrary user-supplied commands are never executed.
 */
public enum ValidationGoal {
    VALIDATE("validate"),
    COMPILE("compile"),
    TEST("test"),
    VERIFY("verify");

    private final String mavenGoal;

    ValidationGoal(String mavenGoal) {
        this.mavenGoal = mavenGoal;
    }

    public String mavenGoal() {
        return mavenGoal;
    }

    public static ValidationGoal fromString(String value) {
        if (value == null || value.isBlank()) {
            return TEST;
        }
        String normalized = value.trim().toLowerCase();
        for (ValidationGoal goal : values()) {
            if (goal.mavenGoal.equals(normalized)) {
                return goal;
            }
        }
        throw new IllegalArgumentException(
                "Unsupported Maven validation goal: '" + value
                        + "'. Allowed goals: validate, compile, test, verify."
        );
    }
}
