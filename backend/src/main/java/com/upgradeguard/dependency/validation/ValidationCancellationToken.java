package com.upgradeguard.dependency.validation;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Thread-safe cancellation token tracking active Docker containers and Maven
 * processes for a single validation run. Supports idempotent cancellation and
 * handles races where a container registers just as cancellation is requested.
 */
public final class ValidationCancellationToken {

    private static final Logger log = LoggerFactory.getLogger(ValidationCancellationToken.class);

    private final AtomicBoolean cancelled = new AtomicBoolean(false);
    private final Map<String, Optional<Process>> activeProcesses = new ConcurrentHashMap<>();
    private final Consumer<String> containerForceRemover;

    public ValidationCancellationToken() {
        this(containerName -> {
            // No-op default for tests that do not supply a Docker remover.
        });
    }

    public ValidationCancellationToken(Consumer<String> containerForceRemover) {
        this.containerForceRemover = containerForceRemover == null ? name -> {} : containerForceRemover;
    }

    public boolean isCancelled() {
        return cancelled.get();
    }

    /**
     * Registers an active container name and optional live process. If cancellation
     * was already requested before registration completed, the process and container
     * are terminated immediately.
     */
    public void register(String containerName, Process process) {
        if (containerName == null || containerName.isBlank()) {
            return;
        }
        Optional<Process> handle = Optional.ofNullable(process);
        activeProcesses.put(containerName, handle);
        if (cancelled.get()) {
            terminateEntry(containerName, handle.orElse(null));
            activeProcesses.remove(containerName);
        }
    }

    public void unregister(String containerName) {
        if (containerName == null || containerName.isBlank()) {
            return;
        }
        activeProcesses.remove(containerName);
    }

    /**
     * Requests cancellation idempotently, terminating all active processes and
     * requesting forced removal of all active Docker containers.
     *
     * @return {@code true} if this call transitioned the token to cancelled,
     * {@code false} if cancellation had already been requested.
     */
    public boolean cancel() {
        boolean firstCancel = cancelled.compareAndSet(false, true);
        for (Map.Entry<String, Optional<Process>> entry : activeProcesses.entrySet()) {
            terminateEntry(entry.getKey(), entry.getValue().orElse(null));
        }
        activeProcesses.clear();
        return firstCancel;
    }

    public int activeCount() {
        return activeProcesses.size();
    }

    private void terminateEntry(String containerName, Process process) {
        if (process != null && process.isAlive()) {
            try {
                process.destroyForcibly();
            } catch (Exception e) {
                log.warn("Failed to destroy process for container {}", containerName, e);
            }
        }
        try {
            containerForceRemover.accept(containerName);
        } catch (Exception e) {
            log.warn("Failed to force-remove cancelled container {}", containerName, e);
        }
    }
}
