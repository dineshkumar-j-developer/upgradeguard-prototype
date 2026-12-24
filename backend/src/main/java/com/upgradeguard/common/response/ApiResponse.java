package com.upgradeguard.common.response;

import com.upgradeguard.dependency.discovery.DiscoveryDiagnostic;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Consistent JSON response envelope used by Milestone 3+ REST APIs.
 */
public record ApiResponse<T>(
        boolean success,
        int status,
        String message,
        T data,
        List<DiscoveryDiagnostic> diagnostics,
        Map<String, String> errors,
        Instant timestamp
) {
    public ApiResponse {
        diagnostics = diagnostics == null ? List.of() : List.copyOf(diagnostics);
        errors = errors == null ? Map.of() : Map.copyOf(errors);
        timestamp = timestamp == null ? Instant.now() : timestamp;
    }

    public static <T> ApiResponse<T> ok(String message, T data) {
        return new ApiResponse<>(true, 200, message, data, List.of(), Map.of(), Instant.now());
    }

    public static <T> ApiResponse<T> ok(String message, T data, List<DiscoveryDiagnostic> diagnostics) {
        return new ApiResponse<>(true, 200, message, data, diagnostics, Map.of(), Instant.now());
    }

    public static <T> ApiResponse<T> created(String message, T data) {
        return new ApiResponse<>(true, 201, message, data, List.of(), Map.of(), Instant.now());
    }

    public static <T> ApiResponse<T> created(String message, T data, List<DiscoveryDiagnostic> diagnostics) {
        return new ApiResponse<>(true, 201, message, data, diagnostics, Map.of(), Instant.now());
    }

    public static <T> ApiResponse<T> error(int status, String message) {
        return new ApiResponse<>(false, status, message, null, List.of(), Map.of(), Instant.now());
    }

    public static <T> ApiResponse<T> error(int status, String message, Map<String, String> errors) {
        return new ApiResponse<>(false, status, message, null, List.of(), errors, Instant.now());
    }
}
