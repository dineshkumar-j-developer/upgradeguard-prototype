package com.upgradeguard.dependency.validation;

/**
 * Strict validation execution status.
 *
 * <ul>
 *   <li>{@link #ACTUAL}: Maven genuinely executed in an isolated environment.</li>
 *   <li>{@link #SIMULATED}: No real Maven execution occurred; result is simulated/static.</li>
 *   <li>{@link #NOT_PERFORMED}: Validation could not safely or reliably be executed.</li>
 * </ul>
 */
public enum ValidationStatus {
    ACTUAL,
    SIMULATED,
    NOT_PERFORMED
}
