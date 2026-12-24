package com.upgradeguard.analysis.dto;

import java.util.List;

/**
 * Optional filter and repository settings when resolving context-specific
 * effective models and transitive dependency graphs.
 */
public record ResolveGraphsRequest(
        List<String> contextIds,
        Boolean mavenCentralEnabled,
        Boolean allowPomRepositories,
        Boolean offline
) {
}
