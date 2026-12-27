package com.upgradeguard.dependency.validation;

/**
 * Detects Maven build lifecycle stages from live stdout/stderr log lines.
 */
public final class MavenStageDetector {

    private MavenStageDetector() {
    }

    public static ValidationExecutionStage detectFromLine(String line, ValidationExecutionStage current) {
        if (line == null || line.isBlank()) {
            return current;
        }
        String lower = line.toLowerCase();
        if (lower.contains("maven-surefire-plugin")
                || lower.contains("t e s t s")
                || lower.contains("running org.")
                || lower.contains("running com.")
                || lower.contains("tests run:")) {
            return ValidationExecutionStage.RUNNING_TESTS;
        }
        if (lower.contains("maven-compiler-plugin")
                || lower.contains("compiling ")
                || lower.contains("nothing to compile")) {
            return ValidationExecutionStage.COMPILING;
        }
        if (lower.contains("downloading from ")
                || lower.contains("downloaded from ")
                || lower.contains("resolving dependencies")
                || lower.contains("maven-enforcer-plugin")) {
            return current == ValidationExecutionStage.COMPILING || current == ValidationExecutionStage.RUNNING_TESTS
                    ? current
                    : ValidationExecutionStage.DEPENDENCY_RESOLUTION;
        }
        return current;
    }
}
