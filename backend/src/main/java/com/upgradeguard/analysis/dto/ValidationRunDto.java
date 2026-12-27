package com.upgradeguard.analysis.dto;

import com.upgradeguard.dependency.validation.ValidationRunStatus;

import java.time.Instant;

/**
 * Execution state snapshot for an asynchronous validation run.
 */
public record ValidationRunDto(
        String runId,
        String analysisId,
        String projectId,
        String repositoryUrl,
        ValidationRunStatus status,
        String goal,
        String currentContextId,
        Integer timeoutSeconds,
        boolean unlimitedTimeout,
        Instant startedAt,
        Instant finishedAt,
        int totalRepresentatives,
        int completedRepresentatives,
        int cancelledRepresentatives,
        boolean cancellationRequested,
        ValidationSummaryDto summary,
        String message
) {
}
