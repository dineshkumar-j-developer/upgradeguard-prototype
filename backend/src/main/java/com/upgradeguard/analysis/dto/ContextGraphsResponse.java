package com.upgradeguard.analysis.dto;

import java.util.List;

public record ContextGraphsResponse(
        String projectId,
        int contextCount,
        List<ContextGraphDto> graphs
) {
}
