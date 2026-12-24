package com.upgradeguard.dependency.graph;

/**
 * Outcome assigned to a directed edge in a resolved Maven dependency graph.
 */
public enum DependencyEdgeOutcome {
    /** Chosen as part of the resolved graph. */
    SELECTED,
    /** Omitted because Maven mediation selected a different version of the same artifact. */
    OMITTED_FOR_CONFLICT,
    /** Omitted because an identical version was already selected at another path. */
    OMITTED_FOR_DUPLICATE,
    /** Artifact was relocated to another coordinate by Maven metadata. */
    RELOCATED,
    /** Traversal stopped because the configured maximum depth limit was reached. */
    DEPTH_LIMIT_EXCEEDED,
    /** Edge could not be resolved (e.g., missing version or failed artifact descriptor). */
    UNRESOLVED
}
