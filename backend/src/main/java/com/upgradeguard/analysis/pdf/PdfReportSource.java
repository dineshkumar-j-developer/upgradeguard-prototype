package com.upgradeguard.analysis.pdf;

import com.upgradeguard.analysis.dto.FinalAnalysisReportResponse;
import com.upgradeguard.analysis.dto.ProjectDiscoveryResponse;
import com.upgradeguard.dependency.discovery.MavenBuildContext;

import java.util.List;
import java.util.Objects;

/**
 * Bundles the consolidated {@link FinalAnalysisReportResponse} with optional
 * discovery and build-context metadata from the analysis session so the PDF
 * report can render complete project, profile, and environment details without
 * altering the JSON report contract.
 */
public record PdfReportSource(
        FinalAnalysisReportResponse report,
        ProjectDiscoveryResponse discovery,
        List<MavenBuildContext> buildContexts
) {
    public PdfReportSource {
        Objects.requireNonNull(report, "report must not be null");
        buildContexts = buildContexts == null ? List.of() : List.copyOf(buildContexts);
    }

    public static PdfReportSource fromReportOnly(FinalAnalysisReportResponse report) {
        return new PdfReportSource(report, null, List.of());
    }
}
