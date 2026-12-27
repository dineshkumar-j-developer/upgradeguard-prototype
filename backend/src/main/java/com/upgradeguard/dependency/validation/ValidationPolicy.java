package com.upgradeguard.dependency.validation;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Configurable policy governing isolated representative-context Maven validation.
 *
 * <p>A {@code null} {@code timeoutSeconds} represents an unlimited timeout (no
 * artificial execution timeout is applied). When non-null, it must be a positive
 * integer number of seconds.
 *
 * <p>Memory limits are bounded to prevent accidental unlimited heap allocation
 * while giving realistic headroom for multi-module Maven builds and Surefire forks.
 */
public record ValidationPolicy(
        boolean enabled,
        boolean dockerEnabled,
        boolean simulateWhenUnavailable,
        ValidationGoal goal,
        Integer timeoutSeconds,
        String memoryLimit,
        String cpuLimit,
        boolean networkIsolated,
        int mavenHeapMb,
        int surefireForkHeapMb
) {
    public static final int DEFAULT_TIMEOUT_SECONDS = 600;
    public static final String DEFAULT_MEMORY_LIMIT = "3072m";
    public static final String DEFAULT_CPU_LIMIT = "2.0";
    public static final int DEFAULT_MAVEN_HEAP_MB = 1024;
    public static final int DEFAULT_SUREFIRE_FORK_HEAP_MB = 1024;

    private static final Pattern MEMORY_PATTERN = Pattern.compile("^(\\d+)([kKmMgG]?)$");

    public ValidationPolicy {
        goal = goal == null ? ValidationGoal.TEST : goal;
        if (timeoutSeconds != null && timeoutSeconds < 1) {
            throw new IllegalArgumentException("timeoutSeconds must be a positive integer or null for unlimited");
        }
        memoryLimit = (memoryLimit == null || memoryLimit.isBlank()) ? DEFAULT_MEMORY_LIMIT : memoryLimit.trim();
        cpuLimit = (cpuLimit == null || cpuLimit.isBlank()) ? DEFAULT_CPU_LIMIT : cpuLimit.trim();
        int containerMb = parseMemoryMb(memoryLimit);
        if (containerMb < 256) {
            throw new IllegalArgumentException("memoryLimit must be at least 256m (got: " + memoryLimit + ")");
        }
        if (mavenHeapMb < 128) {
            throw new IllegalArgumentException("mavenHeapMb must be at least 128");
        }
        if (surefireForkHeapMb < 128) {
            throw new IllegalArgumentException("surefireForkHeapMb must be at least 128");
        }
        if (mavenHeapMb + surefireForkHeapMb > containerMb) {
            throw new IllegalArgumentException(
                    "Combined mavenHeapMb (" + mavenHeapMb + "m) + surefireForkHeapMb (" + surefireForkHeapMb
                            + "m) cannot exceed container memoryLimit (" + containerMb + "m)"
            );
        }
    }

    /**
     * Backward-compatible constructor using default JVM heap sizes bounded to the container limit.
     */
    public ValidationPolicy(
            boolean enabled,
            boolean dockerEnabled,
            boolean simulateWhenUnavailable,
            ValidationGoal goal,
            Integer timeoutSeconds,
            String memoryLimit,
            String cpuLimit,
            boolean networkIsolated
    ) {
        this(
                enabled,
                dockerEnabled,
                simulateWhenUnavailable,
                goal,
                timeoutSeconds,
                memoryLimit,
                cpuLimit,
                networkIsolated,
                safeDefaultHeapMb(memoryLimit, DEFAULT_MAVEN_HEAP_MB),
                safeDefaultHeapMb(memoryLimit, DEFAULT_SUREFIRE_FORK_HEAP_MB)
        );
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
                DEFAULT_MEMORY_LIMIT,
                DEFAULT_CPU_LIMIT,
                true,
                DEFAULT_MAVEN_HEAP_MB,
                DEFAULT_SUREFIRE_FORK_HEAP_MB
        );
    }

    static int parseMemoryMb(String memoryLimit) {
        if (memoryLimit == null || memoryLimit.isBlank()) {
            return parseMemoryMb(DEFAULT_MEMORY_LIMIT);
        }
        Matcher matcher = MEMORY_PATTERN.matcher(memoryLimit.trim());
        if (!matcher.matches()) {
            throw new IllegalArgumentException("Invalid memoryLimit format (expected e.g. 2048m or 3g): " + memoryLimit);
        }
        long value = Long.parseLong(matcher.group(1));
        String unit = matcher.group(2).toLowerCase();
        return switch (unit) {
            case "g" -> (int) (value * 1024L);
            case "k" -> (int) Math.max(1L, value / 1024L);
            default -> (int) value;
        };
    }

    private static int safeDefaultHeapMb(String memoryLimit, int preferredMb) {
        try {
            int containerMb = parseMemoryMb((memoryLimit == null || memoryLimit.isBlank()) ? DEFAULT_MEMORY_LIMIT : memoryLimit);
            // Leave headroom for metaspace, threads, JaCoCo, OS, and tmpfs.
            int maxPerJvm = Math.max(128, (containerMb * 3) / 8);
            return Math.min(preferredMb, maxPerJvm);
        } catch (IllegalArgumentException e) {
            return preferredMb;
        }
    }
}
