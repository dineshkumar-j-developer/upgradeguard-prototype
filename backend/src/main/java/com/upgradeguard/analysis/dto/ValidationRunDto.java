package com.upgradeguard.analysis.dto;

import com.upgradeguard.dependency.validation.StageTransition;
import com.upgradeguard.dependency.validation.ValidationExecutionStage;
import com.upgradeguard.dependency.validation.ValidationRunStatus;

import java.time.Instant;
import java.util.List;

/**
 * Execution state snapshot for an asynchronous validation run.
 */
public record ValidationRunDto(
        String runId,
        String analysisId,
        String projectId,
        String repositoryUrl,
        ValidationRunStatus status,
        ValidationExecutionStage stage,
        String goal,
        String currentContextId,
        Integer timeoutSeconds,
        boolean unlimitedTimeout,
        Instant startedAt,
        Instant lastActivityAt,
        Instant finishedAt,
        int totalRepresentatives,
        int completedRepresentatives,
        int cancelledRepresentatives,
        boolean cancellationRequested,
        List<String> latestLogLines,
        List<StageTransition> stageHistory,
        ValidationSummaryDto summary,
        String message
) {
    public ValidationRunDto {
        latestLogLines = latestLogLines == null ? List.of() : List.copyOf(latestLogLines);
        stageHistory = stageHistory == null ? List.of() : List.copyOf(stageHistory);
    }
}
