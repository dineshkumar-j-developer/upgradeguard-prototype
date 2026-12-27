package com.upgradeguard.dependency.validation;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Executes Docker commands using {@link ProcessBuilder} with configurable
 * finite or unlimited timeouts, bounded output capture, cooperative
 * cancellation, and forced container cleanup on timeout or cancellation.
 */
@Component
public class ProcessDockerCommandExecutor implements DockerCommandExecutor {

    private static final Logger log = LoggerFactory.getLogger(ProcessDockerCommandExecutor.class);
    private static final int MAX_OUTPUT_BYTES = 64 * 1024;
    private static final long POLL_INTERVAL_MS = 200L;

    @Override
    public boolean isDockerAvailable() {
        try {
            Process process = new ProcessBuilder("docker", "info", "--format", "{{.ServerVersion}}")
                    .redirectErrorStream(true)
                    .start();
            boolean finished = process.waitFor(5, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                return false;
            }
            return process.exitValue() == 0;
        } catch (IOException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    @Override
    public DockerExecutionOutput run(
            String containerName,
            List<String> dockerArgs,
            Integer timeoutSeconds,
            ValidationCancellationToken cancellationToken
    ) throws IOException, InterruptedException {
        if (timeoutSeconds != null && timeoutSeconds < 1) {
            throw new IllegalArgumentException("timeoutSeconds must be a positive integer or null for unlimited");
        }
        if (cancellationToken != null && cancellationToken.isCancelled()) {
            forceRemoveContainer(containerName);
            return new DockerExecutionOutput(-1, false, true, "", "Validation cancelled before container started.");
        }

        List<String> command = new ArrayList<>();
        command.add("docker");
        command.addAll(dockerArgs);

        Process process = new ProcessBuilder(command).start();
        if (cancellationToken != null) {
            cancellationToken.register(containerName, process);
        }

        StreamCollector stdoutCollector = new StreamCollector(process.getInputStream());
        StreamCollector stderrCollector = new StreamCollector(process.getErrorStream());
        Thread outThread = new Thread(stdoutCollector, "docker-stdout-" + containerName);
        Thread errThread = new Thread(stderrCollector, "docker-stderr-" + containerName);
        outThread.setDaemon(true);
        errThread.setDaemon(true);
        outThread.start();
        errThread.start();

        boolean timedOut = false;
        boolean cancelled = false;
        long deadlineNanos = timeoutSeconds == null
                ? Long.MAX_VALUE
                : System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSeconds);

        try {
            while (true) {
                if (cancellationToken != null && cancellationToken.isCancelled()) {
                    cancelled = true;
                    break;
                }

                long waitMs = POLL_INTERVAL_MS;
                if (timeoutSeconds != null) {
                    long remainingNanos = deadlineNanos - System.nanoTime();
                    if (remainingNanos <= 0L) {
                        timedOut = true;
                        break;
                    }
                    long remainingMs = TimeUnit.NANOSECONDS.toMillis(remainingNanos);
                    waitMs = Math.max(1L, Math.min(POLL_INTERVAL_MS, remainingMs));
                }

                if (process.waitFor(waitMs, TimeUnit.MILLISECONDS)) {
                    break;
                }
            }

            if (cancelled || timedOut) {
                process.destroyForcibly();
                forceRemoveContainer(containerName);
            }
        } catch (InterruptedException e) {
            if (cancellationToken != null && cancellationToken.isCancelled()) {
                cancelled = true;
                process.destroyForcibly();
                forceRemoveContainer(containerName);
            } else {
                process.destroyForcibly();
                forceRemoveContainer(containerName);
                throw e;
            }
        } finally {
            if (cancellationToken != null) {
                cancellationToken.unregister(containerName);
            }
            outThread.join(2000);
            errThread.join(2000);
        }

        int exitCode = (timedOut || cancelled) ? -1 : process.exitValue();
        return new DockerExecutionOutput(
                exitCode,
                timedOut,
                cancelled,
                stdoutCollector.content(),
                stderrCollector.content()
        );
    }

    @Override
    public void forceRemoveContainer(String containerName) {
        if (containerName == null || containerName.isBlank()) {
            return;
        }
        try {
            Process cleanup = new ProcessBuilder("docker", "rm", "-f", containerName)
                    .redirectErrorStream(true)
                    .start();
            boolean finished = cleanup.waitFor(5, TimeUnit.SECONDS);
            if (!finished) {
                cleanup.destroyForcibly();
            }
        } catch (Exception e) {
            log.warn("Unable to force-remove container {}", containerName, e);
        }
    }

    private static final class StreamCollector implements Runnable {
        private final InputStream stream;
        private final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        private volatile boolean truncated;

        StreamCollector(InputStream stream) {
            this.stream = stream;
        }

        @Override
        public void run() {
            byte[] chunk = new byte[2048];
            try (InputStream in = stream) {
                int read;
                while ((read = in.read(chunk)) != -1) {
                    int remaining = MAX_OUTPUT_BYTES - buffer.size();
                    if (remaining > 0) {
                        buffer.write(chunk, 0, Math.min(read, remaining));
                    } else {
                        truncated = true;
                    }
                }
            } catch (IOException ignored) {
                // Stream closed on process termination.
            }
        }

        String content() {
            String text = buffer.toString(StandardCharsets.UTF_8);
            return truncated ? text + "\n...[truncated]" : text;
        }
    }
}
