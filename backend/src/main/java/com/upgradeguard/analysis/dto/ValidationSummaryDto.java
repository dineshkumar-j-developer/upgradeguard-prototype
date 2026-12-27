package com.upgradeguard.analysis.dto;

import com.upgradeguard.dependency.validation.RepresentativeValidationResult;

import java.util.List;

public record ValidationSummaryDto(
        int totalRepresentatives,
        int actualCount,
        int simulatedCount,
        int notPerformedCount,
        int passedCount,
        int failedCount,
        int timedOutCount,
        int resourceExhaustedCount,
        int cancelledCount,
        int errorCount,
        List<RepresentativeValidationResult> results
) {
    public ValidationSummaryDto {
        results = results == null ? List.of() : List.copyOf(results);
    }

    /**
     * Backward-compatible constructor without {@code resourceExhaustedCount},
     * {@code cancelledCount}, and {@code errorCount}.
     */
    public ValidationSummaryDto(
            int totalRepresentatives,
            int actualCount,
            int simulatedCount,
            int notPerformedCount,
            int passedCount,
            int failedCount,
            int timedOutCount,
            List<RepresentativeValidationResult> results
    ) {
        this(
                totalRepresentatives,
                actualCount,
                simulatedCount,
                notPerformedCount,
                passedCount,
                failedCount,
                timedOutCount,
                0,
                0,
                0,
                results
        );
    }

    /**
     * Backward-compatible constructor without {@code resourceExhaustedCount}.
     */
    public ValidationSummaryDto(
            int totalRepresentatives,
            int actualCount,
            int simulatedCount,
            int notPerformedCount,
            int passedCount,
            int failedCount,
            int timedOutCount,
            int cancelledCount,
            int errorCount,
            List<RepresentativeValidationResult> results
    ) {
        this(
                totalRepresentatives,
                actualCount,
                simulatedCount,
                notPerformedCount,
                passedCount,
                failedCount,
                timedOutCount,
                0,
                cancelledCount,
                errorCount,
                results
        );
    }
}
