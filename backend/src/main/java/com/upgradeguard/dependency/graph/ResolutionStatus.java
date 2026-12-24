package com.upgradeguard.dependency.graph;

/**
 * Overall status of resolving a dependency graph via Apache Maven Resolver.
 */
public enum ResolutionStatus {
    /** All reachable winning dependencies were collected and resolved without errors. */
    SUCCESS,
    /** Some dependencies resolved, but at least one error, missing artifact, or partial model occurred. */
    PARTIAL,
    /** Dependency graph construction or resolution failed completely. */
    FAILED
}
