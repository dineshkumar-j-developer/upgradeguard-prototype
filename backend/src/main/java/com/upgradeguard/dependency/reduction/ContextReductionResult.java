package com.upgradeguard.dependency.reduction;

import java.util.List;

/**
 * Summary of signature-based context grouping and deterministic representative
 * selection.
 */
public record ContextReductionResult(
        int originalContextCount,
        int distinctSignatureCount,
        int groupCount,
        int representativeContextCount,
        int reductionCount,
        double reductionPercentage,
        List<ContextGroup> groups,
        List<String> limitations
) {
    public ContextReductionResult {
        groups = groups == null ? List.of() : List.copyOf(groups);
        limitations = limitations == null ? List.of() : List.copyOf(limitations);
    }
}
