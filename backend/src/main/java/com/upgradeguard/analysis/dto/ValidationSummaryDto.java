package com.upgradeguard.analysis.dto;

import com.upgradeguard.dependency.validation.RepresentativeValidationResult;

import java.time.Instant;
import java.util.List;

public record ValidationSummaryDto(
        int totalRepresentatives,
        int actualCount,
        int simulatedCount,
        int notPerformedCount,
        int passedCount,
        int failedCount,
        int timedOutCount,
        List<RepresentativeValidationResult> results
) {
    public ValidationSummaryDto {
        results = results == null ? List.of() : List.copyOf(results);
    }
}
