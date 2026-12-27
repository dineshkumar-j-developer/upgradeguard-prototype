package com.upgradeguard.analysis.controller;

import com.upgradeguard.analysis.dto.AnalyzeProjectRequest;
import com.upgradeguard.analysis.dto.BuildContextsResponse;
import com.upgradeguard.analysis.dto.ComparisonResponse;
import com.upgradeguard.analysis.dto.ContextGraphsResponse;
import com.upgradeguard.analysis.dto.FinalAnalysisReportResponse;
import com.upgradeguard.analysis.dto.GenerateContextsRequest;
import com.upgradeguard.analysis.dto.GroupsResponse;
import com.upgradeguard.analysis.dto.ProfilesResponse;
import com.upgradeguard.analysis.dto.ProjectDiscoveryResponse;
import com.upgradeguard.analysis.dto.ResolveGraphsRequest;
import com.upgradeguard.analysis.dto.SignaturesResponse;
import com.upgradeguard.analysis.dto.UpgradeAnalysisResponse;
import com.upgradeguard.analysis.dto.UpgradeProposalRequest;
import com.upgradeguard.analysis.dto.ValidationRequest;
import com.upgradeguard.analysis.dto.ValidationResponse;
import com.upgradeguard.analysis.dto.ValidationRunDto;
import com.upgradeguard.analysis.service.PrototypeAnalysisService;
import com.upgradeguard.common.response.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.util.List;

/**
 * REST endpoints exposing the UpgradeGuard discovery, build-context generation,
 * dependency graph resolution, upgrade comparison, impact signatures, and
 * coverage-preserving context reduction workflow.
 */
@RestController
@RequestMapping("/api")
public class AnalysisController {

    private final PrototypeAnalysisService analysisService;

    public AnalysisController(PrototypeAnalysisService analysisService) {
        this.analysisService = analysisService;
    }

    @PostMapping("/projects/analyze")
    public ResponseEntity<ApiResponse<ProjectDiscoveryResponse>> analyzeProject(
            @Valid @RequestBody AnalyzeProjectRequest request
    ) throws IOException, InterruptedException {
        ProjectDiscoveryResponse response = analysisService.analyzeRepository(request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.created(
                        "Repository discovery completed.",
                        response,
                        response.diagnostics()
                ));
    }

    @GetMapping("/projects/{projectId}/discovery")
    public ResponseEntity<ApiResponse<ProjectDiscoveryResponse>> getDiscovery(
            @PathVariable String projectId
    ) {
        ProjectDiscoveryResponse response = analysisService.getDiscovery(projectId);
        return ResponseEntity.ok(ApiResponse.ok(
                "Project discovery retrieved.",
                response,
                response.diagnostics()
        ));
    }

    @GetMapping("/projects/{projectId}/profiles")
    public ResponseEntity<ApiResponse<ProfilesResponse>> getProfiles(
            @PathVariable String projectId
    ) {
        ProfilesResponse response = analysisService.getProfiles(projectId);
        return ResponseEntity.ok(ApiResponse.ok("Discovered Maven profiles retrieved.", response));
    }

    @PostMapping("/projects/{projectId}/contexts/generate")
    public ResponseEntity<ApiResponse<BuildContextsResponse>> generateContexts(
            @PathVariable String projectId,
            @Valid @RequestBody GenerateContextsRequest request
    ) {
        BuildContextsResponse response = analysisService.generateContexts(projectId, request);
        return ResponseEntity.ok(ApiResponse.ok("Build contexts generated from explicit matrix.", response));
    }

    @GetMapping("/projects/{projectId}/contexts")
    public ResponseEntity<ApiResponse<BuildContextsResponse>> getContexts(
            @PathVariable String projectId
    ) {
        BuildContextsResponse response = analysisService.getContexts(projectId);
        return ResponseEntity.ok(ApiResponse.ok("Generated build contexts retrieved.", response));
    }

    @PostMapping("/projects/{projectId}/graphs")
    public ResponseEntity<ApiResponse<ContextGraphsResponse>> resolveGraphs(
            @PathVariable String projectId,
            @RequestBody(required = false) ResolveGraphsRequest request
    ) {
        ContextGraphsResponse response = analysisService.resolveGraphs(projectId, request);
        return ResponseEntity.ok(ApiResponse.ok("Context-specific dependency graphs resolved.", response));
    }

    @GetMapping("/projects/{projectId}/graphs")
    public ResponseEntity<ApiResponse<ContextGraphsResponse>> getGraphs(
            @PathVariable String projectId
    ) {
        ContextGraphsResponse response = analysisService.getGraphs(projectId);
        return ResponseEntity.ok(ApiResponse.ok("Context-specific dependency graphs retrieved.", response));
    }

    @PostMapping("/projects/{projectId}/analysis/upgrade")
    public ResponseEntity<ApiResponse<UpgradeAnalysisResponse>> runUpgradeAnalysis(
            @PathVariable String projectId,
            @Valid @RequestBody UpgradeProposalRequest request
    ) throws IOException {
        UpgradeAnalysisResponse response = analysisService.runUpgradeAnalysis(projectId, request);
        String msg = response.hasAnyResolutionFailures()
                ? "Upgrade analysis completed with partial or failed resolutions."
                : "Upgrade analysis completed successfully.";
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.created(msg, response));
    }

    @GetMapping("/analysis/{analysisId}")
    public ResponseEntity<ApiResponse<UpgradeAnalysisResponse>> getAnalysis(
            @PathVariable String analysisId
    ) {
        UpgradeAnalysisResponse response = analysisService.getAnalysis(analysisId);
        return ResponseEntity.ok(ApiResponse.ok("Upgrade analysis retrieved.", response));
    }

    @GetMapping("/analysis/{analysisId}/comparison")
    public ResponseEntity<ApiResponse<ComparisonResponse>> getComparison(
            @PathVariable String analysisId
    ) {
        ComparisonResponse response = analysisService.getComparison(analysisId);
        return ResponseEntity.ok(ApiResponse.ok("Before/after dependency comparison retrieved.", response));
    }

    @GetMapping("/analysis/{analysisId}/signatures")
    public ResponseEntity<ApiResponse<SignaturesResponse>> getSignatures(
            @PathVariable String analysisId
    ) {
        SignaturesResponse response = analysisService.getSignatures(analysisId);
        return ResponseEntity.ok(ApiResponse.ok("Impact signatures retrieved.", response));
    }

    @GetMapping("/analysis/{analysisId}/groups")
    public ResponseEntity<ApiResponse<GroupsResponse>> getGroups(
            @PathVariable String analysisId
    ) {
        GroupsResponse response = analysisService.getGroups(analysisId);
        return ResponseEntity.ok(ApiResponse.ok("Context groups and representatives retrieved.", response));
    }

    @PostMapping("/analysis/{analysisId}/validation")
    public ResponseEntity<ApiResponse<ValidationResponse>> validateRepresentatives(
            @PathVariable String analysisId,
            @Valid @RequestBody(required = false) ValidationRequest request
    ) {
        ValidationResponse response = analysisService.validateRepresentatives(analysisId, request);
        return ResponseEntity.ok(ApiResponse.ok(
                "Representative-context validation completed.",
                response
        ));
    }

    @PostMapping("/analysis/{analysisId}/validation/runs")
    public ResponseEntity<ApiResponse<ValidationRunDto>> startValidationRun(
            @PathVariable String analysisId,
            @Valid @RequestBody(required = false) ValidationRequest request
    ) {
        ValidationRunDto run = analysisService.startValidationRun(analysisId, request);
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(ApiResponse.ok(
                        "Validation run started.",
                        run
                ));
    }

    @GetMapping("/analysis/{analysisId}/validation/runs/latest")
    public ResponseEntity<ApiResponse<ValidationRunDto>> getLatestValidationRun(
            @PathVariable String analysisId
    ) {
        ValidationRunDto run = analysisService.getLatestValidationRun(analysisId).orElse(null);
        return ResponseEntity.ok(ApiResponse.ok(
                run == null ? "No validation run started yet." : "Latest validation run retrieved.",
                run
        ));
    }

    @GetMapping("/analysis/{analysisId}/validation/runs/{runId}")
    public ResponseEntity<ApiResponse<ValidationRunDto>> getValidationRun(
            @PathVariable String analysisId,
            @PathVariable String runId
    ) {
        ValidationRunDto run = analysisService.getValidationRun(analysisId, runId);
        return ResponseEntity.ok(ApiResponse.ok(
                "Validation run retrieved.",
                run
        ));
    }

    @PostMapping("/analysis/{analysisId}/validation/runs/{runId}/cancel")
    public ResponseEntity<ApiResponse<ValidationRunDto>> cancelValidationRun(
            @PathVariable String analysisId,
            @PathVariable String runId
    ) {
        ValidationRunDto run = analysisService.cancelValidationRun(analysisId, runId);
        return ResponseEntity.ok(ApiResponse.ok(
                run.cancellationRequested()
                        ? "Validation cancellation requested."
                        : "Validation run is already finished.",
                run
        ));
    }

    @GetMapping("/validation/runs/active")
    public ResponseEntity<ApiResponse<List<ValidationRunDto>>> getActiveValidationRuns() {
        List<ValidationRunDto> activeRuns = analysisService.getActiveValidationRuns();
        return ResponseEntity.ok(ApiResponse.ok(
                "Active validation runs retrieved.",
                activeRuns
        ));
    }

    @GetMapping("/analysis/{analysisId}/report")
    public ResponseEntity<ApiResponse<FinalAnalysisReportResponse>> getReport(
            @PathVariable String analysisId
    ) {
        FinalAnalysisReportResponse report = analysisService.getReport(analysisId);
        return ResponseEntity.ok(ApiResponse.ok(
                "Consolidated analysis report retrieved.",
                report,
                report.diagnostics()
        ));
    }

    @GetMapping(value = "/analysis/{analysisId}/report/pdf", produces = MediaType.APPLICATION_PDF_VALUE)
    public ResponseEntity<byte[]> downloadReportPdf(
            @PathVariable String analysisId
    ) {
        try {
            byte[] pdfBytes = analysisService.generateReportPdf(analysisId);
            String safeId = analysisId.replaceAll("[^A-Za-z0-9._-]", "_");
            String filename = "UpgradeGuard_Analysis_" + safeId + ".pdf";

            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_PDF);
            headers.setContentDisposition(ContentDisposition.attachment().filename(filename).build());
            headers.setContentLength(pdfBytes.length);

            return new ResponseEntity<>(pdfBytes, headers, HttpStatus.OK);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to generate PDF report for analysis: " + analysisId, e);
        }
    }
}
