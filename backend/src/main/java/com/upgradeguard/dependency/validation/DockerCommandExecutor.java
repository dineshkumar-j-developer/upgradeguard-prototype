package com.upgradeguard.dependency.validation;

import java.io.IOException;
import java.util.List;

/**
 * Abstraction for executing isolated Docker-based Maven commands so tests can
 * verify timeout, failure, cleanup, and Docker-unavailable behavior cleanly.
 */
public interface DockerCommandExecutor {

    boolean isDockerAvailable();

    DockerExecutionOutput run(
            String containerName,
            List<String> dockerArgs,
            int timeoutSeconds
    ) throws IOException, InterruptedException;

    record DockerExecutionOutput(
            int exitCode,
            boolean timedOut,
            String stdout,
            String stderr
    ) {
    }
}
