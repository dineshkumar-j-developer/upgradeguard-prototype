package com.upgradeguard.analysis.dto;

import com.upgradeguard.dependency.reduction.ContextReductionResult;

public record GroupsResponse(
        String analysisId,
        String projectId,
        ContextReductionResult reduction
) {
}
