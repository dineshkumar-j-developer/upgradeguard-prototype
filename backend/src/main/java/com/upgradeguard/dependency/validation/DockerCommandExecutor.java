package com.upgradeguard.dependency.validation;

import java.io.IOException;
import java.util.List;

/**
 * Abstraction for executing isolated Docker-based Maven commands so tests can
 * verify timeout, unlimited execution, cancellation, failure, cleanup, live
 * progress monitoring, and Docker-unavailable behavior cleanly.
 */
public interface DockerCommandExecutor {

    /**
     * Listener notified as live output arrives from a running container.
     */
    interface ExecutionListener {
        default void onLogLine(String line) {
        }

        default void onActivity() {
        }
    }

    boolean isDockerAvailable();

    default DockerExecutionOutput run(
            String containerName,
            List<String> dockerArgs,
            int timeoutSeconds
    ) throws IOException, InterruptedException {
        return run(containerName, dockerArgs, Integer.valueOf(timeoutSeconds), null, null);
    }

    default DockerExecutionOutput run(
            String containerName,
            List<String> dockerArgs,
            Integer timeoutSeconds
    ) throws IOException, InterruptedException {
        return run(containerName, dockerArgs, timeoutSeconds, null, null);
    }

    default DockerExecutionOutput run(
            String containerName,
            List<String> dockerArgs,
            Integer timeoutSeconds,
            ValidationCancellationToken cancellationToken
    ) throws IOException, InterruptedException {
        int effectiveTimeout = timeoutSeconds == null ? Integer.MAX_VALUE : timeoutSeconds;
        return run(containerName, dockerArgs, effectiveTimeout);
    }

    /**
     * Executes a Docker command with either a finite positive {@code timeoutSeconds}
     * or {@code null} for unlimited execution, supporting cooperative cancellation
     * and live output/heartbeat callbacks.
     */
    default DockerExecutionOutput run(
            String containerName,
            List<String> dockerArgs,
            Integer timeoutSeconds,
            ValidationCancellationToken cancellationToken,
            ExecutionListener listener
    ) throws IOException, InterruptedException {
        return run(containerName, dockerArgs, timeoutSeconds, cancellationToken);
    }

    /**
     * Attempts to force-remove a Docker container by name.
     */
    default void forceRemoveContainer(String containerName) {
        // Default no-op for test doubles.
    }

    record DockerExecutionOutput(
            int exitCode,
            boolean timedOut,
            boolean cancelled,
            String stdout,
            String stderr
    ) {
        public DockerExecutionOutput(int exitCode, boolean timedOut, String stdout, String stderr) {
            this(exitCode, timedOut, false, stdout, stderr);
        }
    }
}
