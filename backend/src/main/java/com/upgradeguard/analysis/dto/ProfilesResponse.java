package com.upgradeguard.analysis.dto;

import com.upgradeguard.dependency.discovery.MavenProfileDefinition;

import java.util.List;

public record ProfilesResponse(
        String projectId,
        int profileCount,
        List<MavenProfileDefinition> profiles
) {
}
