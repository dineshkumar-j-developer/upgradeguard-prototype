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
 * finite or unlimited timeouts, head+tail bounded output capture (so final
 * Maven build summaries and test results are never lost), live log/heartbeat
 * callbacks, cooperative cancellation, and forced container cleanup.
 */
@Component
public class ProcessDockerCommandExecutor implements DockerCommandExecutor {

    private static final Logger log = LoggerFactory.getLogger(ProcessDockerCommandExecutor.class);
    static final int HEAD_MAX_BYTES = 32 * 1024;
    static final int TAIL_MAX_BYTES = 64 * 1024;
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
            ValidationCancellationToken cancellationToken,
            ExecutionListener listener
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

        StreamCollector stdoutCollector = new StreamCollector(process.getInputStream(), listener);
        StreamCollector stderrCollector = new StreamCollector(process.getErrorStream(), listener);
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
            outThread.join(5000);
            errThread.join(5000);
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

    /**
     * Collects stream bytes keeping both the head (up to {@link #HEAD_MAX_BYTES})
     * and a rolling tail (up to {@link #TAIL_MAX_BYTES}) so Maven build summaries,
     * Surefire results, and final errors are preserved even on huge logs.
     */
    static final class StreamCollector implements Runnable {
        private final InputStream stream;
        private final ExecutionListener listener;
        private final ByteArrayOutputStream headBuffer = new ByteArrayOutputStream();
        private final byte[] tailRing;
        private final int headMaxBytes;
        private final int tailMaxBytes;
        private int tailWritePos = 0;
        private int tailSize = 0;
        private boolean truncated = false;
        private final StringBuilder pendingLine = new StringBuilder();

        StreamCollector(InputStream stream, ExecutionListener listener) {
            this(stream, listener, HEAD_MAX_BYTES, TAIL_MAX_BYTES);
        }

        StreamCollector(InputStream stream, ExecutionListener listener, int headMaxBytes, int tailMaxBytes) {
            this.stream = stream;
            this.listener = listener;
            this.headMaxBytes = headMaxBytes;
            this.tailMaxBytes = tailMaxBytes;
            this.tailRing = new byte[tailMaxBytes];
        }

        @Override
        public void run() {
            byte[] chunk = new byte[2048];
            try (InputStream in = stream) {
                int read;
                while ((read = in.read(chunk)) != -1) {
                    if (listener != null) {
                        listener.onActivity();
                        dispatchLines(chunk, read);
                    }
                    appendBytes(chunk, read);
                }
                flushPendingLine();
            } catch (IOException ignored) {
                flushPendingLine();
                // Stream closed on process termination.
            }
        }

        private void appendBytes(byte[] chunk, int read) {
            int offset = 0;
            if (headBuffer.size() < headMaxBytes) {
                int toHead = Math.min(read, headMaxBytes - headBuffer.size());
                headBuffer.write(chunk, offset, toHead);
                offset += toHead;
            }
            if (offset < read) {
                int remaining = read - offset;
                if (tailSize + remaining > tailMaxBytes) {
                    truncated = true;
                }
                for (int i = offset; i < read; i++) {
                    tailRing[tailWritePos] = chunk[i];
                    tailWritePos = (tailWritePos + 1) % tailMaxBytes;
                    if (tailSize < tailMaxBytes) {
                        tailSize++;
                    }
                }
            }
        }

        private void dispatchLines(byte[] chunk, int read) {
            String text = new String(chunk, 0, read, StandardCharsets.UTF_8);
            for (int i = 0; i < text.length(); i++) {
                char c = text.charAt(i);
                if (c == '\n') {
                    emitLine(pendingLine.toString());
                    pendingLine.setLength(0);
                } else if (c != '\r') {
                    if (pendingLine.length() < 4096) {
                        pendingLine.append(c);
                    }
                }
            }
        }

        private void flushPendingLine() {
            if (listener != null && pendingLine.length() > 0) {
                emitLine(pendingLine.toString());
                pendingLine.setLength(0);
            }
        }

        private void emitLine(String line) {
            String trimmed = line.trim();
            if (!trimmed.isEmpty()) {
                listener.onLogLine(trimmed);
            }
        }

        String content() {
            String head = headBuffer.toString(StandardCharsets.UTF_8);
            if (tailSize == 0) {
                return head;
            }
            byte[] orderedTail = new byte[tailSize];
            int start = (tailWritePos - tailSize + tailMaxBytes) % tailMaxBytes;
            for (int i = 0; i < tailSize; i++) {
                orderedTail[i] = tailRing[(start + i) % tailMaxBytes];
            }
            String tail = new String(orderedTail, StandardCharsets.UTF_8);
            if (truncated) {
                return head + "\n...[middle output truncated; showing head and tail]...\n" + tail;
            }
            return head + tail;
        }
    }
}
