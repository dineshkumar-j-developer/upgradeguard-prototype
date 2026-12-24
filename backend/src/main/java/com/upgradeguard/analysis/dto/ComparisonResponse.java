package com.upgradeguard.analysis.dto;

import com.upgradeguard.dependency.upgrade.UpgradeProposal;

import java.util.List;

public record ComparisonResponse(
        String analysisId,
        String projectId,
        UpgradeProposal proposal,
        List<ContextComparisonDto> comparisons
) {
}
