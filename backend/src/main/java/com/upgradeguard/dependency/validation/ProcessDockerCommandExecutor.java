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
 * Executes Docker commands using {@link ProcessBuilder} with strict timeouts,
 * bounded output capture, and forced container cleanup on timeout.
 */
@Component
public class ProcessDockerCommandExecutor implements DockerCommandExecutor {

    private static final Logger log = LoggerFactory.getLogger(ProcessDockerCommandExecutor.class);
    private static final int MAX_OUTPUT_BYTES = 64 * 1024;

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
            int timeoutSeconds
    ) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>();
        command.add("docker");
        command.addAll(dockerArgs);

        Process process = new ProcessBuilder(command).start();

        StreamCollector stdoutCollector = new StreamCollector(process.getInputStream());
        StreamCollector stderrCollector = new StreamCollector(process.getErrorStream());
        Thread outThread = new Thread(stdoutCollector, "docker-stdout-" + containerName);
        Thread errThread = new Thread(stderrCollector, "docker-stderr-" + containerName);
        outThread.start();
        errThread.start();

        boolean finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS);
        boolean timedOut = !finished;
        if (timedOut) {
            process.destroyForcibly();
            forceRemoveContainer(containerName);
        }

        outThread.join(2000);
        errThread.join(2000);

        int exitCode = timedOut ? -1 : process.exitValue();
        return new DockerExecutionOutput(
                exitCode,
                timedOut,
                stdoutCollector.content(),
                stderrCollector.content()
        );
    }

    private void forceRemoveContainer(String containerName) {
        if (containerName == null || containerName.isBlank()) {
            return;
        }
        try {
            Process cleanup = new ProcessBuilder("docker", "rm", "-f", containerName)
                    .redirectErrorStream(true)
                    .start();
            cleanup.waitFor(5, TimeUnit.SECONDS);
        } catch (Exception e) {
            log.warn("Unable to force-remove timed-out container {}", containerName, e);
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
