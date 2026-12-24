package com.upgradeguard.analysis.dto;

import java.time.Instant;

public record ValidationResponse(
        String analysisId,
        String projectId,
        Instant validatedAt,
        ValidationSummaryDto summary
) {
}
