package com.upgradeguard.dependency.validation;

import java.time.Instant;
import java.util.List;

/**
 * Validation result for a single representative build context and its
 * associated impact signature group.
 */
public record RepresentativeValidationResult(
        String contextId,
        String groupId,
        String signatureHash,
        List<String> memberContextIds,
        ValidationStatus validationStatus,
        ValidationBuildOutcome buildOutcome,
        String goal,
        String command,
        String jdkVersion,
        String mavenVersion,
        String osName,
        List<String> activeProfiles,
        List<String> inactiveProfiles,
        Instant startedAt,
        Instant finishedAt,
        long durationMs,
        Integer exitCode,
        boolean timedOut,
        String stdout,
        String stderr,
        String reason,
        List<String> limitations
) {
    public RepresentativeValidationResult {
        memberContextIds = memberContextIds == null ? List.of() : List.copyOf(memberContextIds);
        activeProfiles = activeProfiles == null ? List.of() : List.copyOf(activeProfiles);
        inactiveProfiles = inactiveProfiles == null ? List.of() : List.copyOf(inactiveProfiles);
        limitations = limitations == null ? List.of() : List.copyOf(limitations);
    }
}
