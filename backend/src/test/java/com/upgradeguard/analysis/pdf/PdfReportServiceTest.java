package com.upgradeguard.analysis.pdf;

import com.upgradeguard.analysis.dto.ContextComparisonDto;
import com.upgradeguard.analysis.dto.ContextGraphDto;
import com.upgradeguard.analysis.dto.FinalAnalysisReportResponse;
import com.upgradeguard.analysis.dto.FinalAnalysisReportResponse.DependencyGraphsSectionDto;
import com.upgradeguard.analysis.dto.FinalAnalysisReportResponse.ProjectSummaryDto;
import com.upgradeguard.analysis.dto.ProjectDiscoveryResponse;
import com.upgradeguard.analysis.dto.ValidationSummaryDto;
import com.upgradeguard.dependency.discovery.DiscoveryDiagnostic;
import com.upgradeguard.dependency.discovery.EffectiveModelStatus;
import com.upgradeguard.dependency.discovery.MavenBuildContext;
import com.upgradeguard.dependency.graph.DependencyEdgeInfo;
import com.upgradeguard.dependency.graph.DependencyEdgeOutcome;
import com.upgradeguard.dependency.graph.DependencyNodeInfo;
import com.upgradeguard.dependency.graph.ModuleDependencyGraph;
import com.upgradeguard.dependency.graph.ResolutionStatus;
import com.upgradeguard.dependency.reduction.ContextGroup;
import com.upgradeguard.dependency.reduction.ContextReductionResult;
import com.upgradeguard.dependency.signature.ImpactSignature;
import com.upgradeguard.dependency.signature.ImpactSignaturePayload;
import com.upgradeguard.dependency.upgrade.AppliedUpgradeModification;
import com.upgradeguard.dependency.upgrade.UpgradeProposal;
import com.upgradeguard.dependency.upgrade.VersionChange;
import com.upgradeguard.dependency.validation.RepresentativeValidationResult;
import com.upgradeguard.dependency.validation.ValidationBuildOutcome;
import com.upgradeguard.dependency.validation.ValidationStatus;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PdfReportServiceTest {

    private final PdfReportService pdfReportService = new PdfReportService();

    @Test
    void generatesValidPdfWhenOptionalFieldsAreMissingAndListsAreEmpty() throws Exception {
        FinalAnalysisReportResponse minimal = new FinalAnalysisReportResponse(
                "analysis-empty-1",
                "project-empty-1",
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null
        );

        byte[] pdfBytes = pdfReportService.generatePdf(minimal);
        assertTrue(pdfBytes.length > 500, "Generated PDF should not be empty");

        try (PDDocument document = Loader.loadPDF(pdfBytes)) {
            assertTrue(document.getNumberOfPages() >= 2, "Report should span multiple pages");
            String text = new PDFTextStripper().getText(document);
            assertTrue(text.contains("Dependency Upgrade Risk Analysis Report"));
            assertTrue(text.contains("analysis-empty-1"));
            assertTrue(text.contains("Not available"));
            assertTrue(text.contains("2. Project and Dependency Overview"));
            assertTrue(text.contains("3. Build Context Analysis"));
            assertTrue(text.contains("4. Before-and-After Dependency Graph Analysis"));
            assertTrue(text.contains("5. Upgrade Impact Analysis"));
            assertTrue(text.contains("6. Impact Signature Analysis"));
            assertTrue(text.contains("7. Coverage-Preserving Build-Context Reduction"));
            assertTrue(text.contains("8. Maven Validation Results"));
            assertTrue(text.contains("9. Final Recommendations and Limitations"));
        }
    }

    @Test
    void generatesRichMultiContextReportWithValidationFailuresSimulatedNotPerformedAndSecretRedaction() throws Exception {
        String leakedToken = "ghp_1234567890abcdefghij1234567890abcd";

        MavenBuildContext ctxLinux21 = new MavenBuildContext(
                "ctx-linux-jdk21-prod", "21", "Linux", "unix", "amd64", "6.8.0",
                Map.of("java.version", "21", "os.name", "Linux"),
                Map.of("env", "production"),
                (Path) null,
                Set.of("prod"), Set.of(), Set.of("prod"), Set.of("dev"),
                "explicit-matrix"
        );
        MavenBuildContext ctxWin21 = new MavenBuildContext(
                "ctx-win-jdk21-dev", "21", "Windows 11", "windows", "amd64", "10.0",
                Map.of("java.version", "21", "os.name", "Windows 11"),
                Map.of("env", "development"),
                (Path) null,
                Set.of("dev"), Set.of(), Set.of("dev"), Set.of("prod"),
                "explicit-matrix"
        );
        MavenBuildContext ctxLinux17 = new MavenBuildContext(
                "ctx-linux-jdk17-prod", "17", "Linux", "unix", "amd64", "6.8.0",
                Map.of("java.version", "17", "os.name", "Linux"),
                Map.of("env", "production"),
                (Path) null,
                Set.of("prod"), Set.of(), Set.of("prod"), Set.of("dev"),
                "explicit-matrix"
        );

        ProjectDiscoveryResponse discovery = new ProjectDiscoveryResponse(
                "proj-1", "demo-service", "Sample Maven project",
                "https://github.com/acme/demo-service", "acme", "demo-service",
                "main", "abcdef1234567890", Instant.parse("2026-12-24T10:00:00Z"),
                List.of(), List.of("pom.xml", "core/pom.xml"),
                List.of(), List.of(), List.of(), List.of(), List.of(), List.of()
        );

        DependencyNodeInfo rootNode = new DependencyNodeInfo(
                "com.acme:demo:jar:1.0.0", "com.acme", "demo", "1.0.0",
                "jar", "", "compile", false, true, 0, true, false, false,
                List.of(), List.of(), null
        );
        DependencyNodeInfo jacksonBefore = new DependencyNodeInfo(
                "com.fasterxml.jackson.core:jackson-databind:jar:2.15.2",
                "com.fasterxml.jackson.core", "jackson-databind", "2.15.2",
                "jar", "", "compile", false, true, 1, true, false, false,
                List.of(), List.of(List.of("com.acme:demo", "com.fasterxml.jackson.core:jackson-databind")), null
        );
        DependencyNodeInfo jacksonAfter = new DependencyNodeInfo(
                "com.fasterxml.jackson.core:jackson-databind:jar:2.17.2",
                "com.fasterxml.jackson.core", "jackson-databind", "2.17.2",
                "jar", "", "compile", false, true, 1, true, false, false,
                List.of(), List.of(List.of("com.acme:demo", "com.fasterxml.jackson.core:jackson-databind")), null
        );
        DependencyNodeInfo addedTransitive = new DependencyNodeInfo(
                "com.fasterxml.jackson.core:jackson-annotations:jar:2.17.2",
                "com.fasterxml.jackson.core", "jackson-annotations", "2.17.2",
                "jar", "", "compile", false, false, 2, true, false, false,
                List.of(), List.of(List.of("com.acme:demo", "jackson-databind", "jackson-annotations")), null
        );

        DependencyEdgeInfo beforeEdge = new DependencyEdgeInfo(
                rootNode.nodeId(), jacksonBefore.nodeId(),
                "com.fasterxml.jackson.core", "jackson-databind", "2.15.2", "2.15.2",
                "compile", "compile", false, 1, DependencyEdgeOutcome.SELECTED,
                null, null, List.of(rootNode.nodeId(), jacksonBefore.nodeId()), null
        );
        DependencyEdgeInfo afterEdge1 = new DependencyEdgeInfo(
                rootNode.nodeId(), jacksonAfter.nodeId(),
                "com.fasterxml.jackson.core", "jackson-databind", "2.17.2", "2.17.2",
                "compile", "compile", false, 1, DependencyEdgeOutcome.SELECTED,
                null, null, List.of(rootNode.nodeId(), jacksonAfter.nodeId()), null
        );
        DependencyEdgeInfo afterEdge2 = new DependencyEdgeInfo(
                jacksonAfter.nodeId(), addedTransitive.nodeId(),
                "com.fasterxml.jackson.core", "jackson-annotations", "2.17.2", "2.17.2",
                "compile", "compile", false, 2, DependencyEdgeOutcome.SELECTED,
                null, null, List.of(rootNode.nodeId(), jacksonAfter.nodeId(), addedTransitive.nodeId()), null
        );

        ModuleDependencyGraph beforeModule = new ModuleDependencyGraph(
                "pom.xml", rootNode.nodeId(), ResolutionStatus.SUCCESS,
                List.of(rootNode, jacksonBefore), List.of(beforeEdge), List.of(), List.of(), List.of()
        );
        ModuleDependencyGraph afterModule = new ModuleDependencyGraph(
                "pom.xml", rootNode.nodeId(), ResolutionStatus.SUCCESS,
                List.of(rootNode, jacksonAfter, addedTransitive), List.of(afterEdge1, afterEdge2), List.of(), List.of(), List.of()
        );

        ContextGraphDto beforeGraph = new ContextGraphDto(
                "ctx-linux-jdk21-prod", ResolutionStatus.SUCCESS, EffectiveModelStatus.SUCCESS,
                List.of("prod"), List.of(beforeModule), List.of(), null
        );
        ContextGraphDto afterGraph = new ContextGraphDto(
                "ctx-linux-jdk21-prod", ResolutionStatus.SUCCESS, EffectiveModelStatus.SUCCESS,
                List.of("prod"), List.of(afterModule), List.of(), null
        );

        ContextComparisonDto comparison = new ContextComparisonDto(
                "ctx-linux-jdk21-prod",
                List.of("prod"),
                ResolutionStatus.SUCCESS,
                ResolutionStatus.SUCCESS,
                List.of(),
                List.of(addedTransitive),
                List.of(),
                List.of(new VersionChange(
                        "com.fasterxml.jackson.core", "jackson-databind", "jar", "",
                        "2.15.2", "2.17.2", "compile", "compile", "UPGRADED",
                        false, false, List.of(), List.of()
                )),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                true, false, false, null
        );

        ImpactSignaturePayload payloadA = new ImpactSignaturePayload(
                ResolutionStatus.SUCCESS, ResolutionStatus.SUCCESS, false,
                List.of(), List.of(),
                List.of("com.fasterxml.jackson.core:jackson-annotations:2.17.2"),
                List.of(),
                List.of("jackson-databind:2.15.2->2.17.2"),
                List.of(), List.of(), List.of()
        );
        ImpactSignaturePayload payloadB = new ImpactSignaturePayload(
                ResolutionStatus.SUCCESS, ResolutionStatus.PARTIAL, true,
                List.of(), List.of("com.example:missing:1.0"),
                List.of(), List.of(), List.of(), List.of(), List.of(), List.of()
        );

        List<ImpactSignature> signatures = List.of(
                new ImpactSignature("ctx-linux-jdk21-prod", "sha256-aaaa111122223333", "{}", payloadA, "captured-dimensions"),
                new ImpactSignature("ctx-linux-jdk17-prod", "sha256-aaaa111122223333", "{}", payloadA, "captured-dimensions"),
                new ImpactSignature("ctx-win-jdk21-dev", "sha256-bbbb444455556666", "{}", payloadB, "captured-dimensions")
        );

        ContextReductionResult reduction = new ContextReductionResult(
                3, 2, 2, 2, 1, 33.33,
                List.of(
                        new ContextGroup("group-1", "sha256-aaaa111122223333", "ctx-linux-jdk21-prod",
                                "lexicographically-first", List.of("ctx-linux-jdk21-prod", "ctx-linux-jdk17-prod"),
                                2, ResolutionStatus.SUCCESS, ResolutionStatus.SUCCESS, payloadA, "Equivalent impact dimensions"),
                        new ContextGroup("group-2", "sha256-bbbb444455556666", "ctx-win-jdk21-dev",
                                "single-member", List.of("ctx-win-jdk21-dev"),
                                1, ResolutionStatus.SUCCESS, ResolutionStatus.PARTIAL, payloadB, "Equivalent impact dimensions")
                ),
                List.of("Signature equivalence does not guarantee runtime compatibility.")
        );

        ValidationSummaryDto validationSummary = new ValidationSummaryDto(
                3, 1, 1, 1, 0, 1, 1,
                List.of(
                        new RepresentativeValidationResult(
                                "ctx-linux-jdk21-prod", "group-1", "sha256-aaaa111122223333",
                                List.of("ctx-linux-jdk21-prod", "ctx-linux-jdk17-prod"),
                                ValidationStatus.ACTUAL, ValidationBuildOutcome.FAILURE,
                                "test", "mvn test -Pprod", "21", "3.9.11", "Linux",
                                List.of("prod"), List.of("dev"),
                                Instant.parse("2026-12-24T10:05:00Z"), Instant.parse("2026-12-24T10:05:12Z"),
                                12000L, 1, false,
                                "Test failure with token " + leakedToken, "AssertionError in DemoTest",
                                "Maven test failed in Docker", List.of()
                        ),
                        new RepresentativeValidationResult(
                                "ctx-win-jdk21-dev", "group-2", "sha256-bbbb444455556666",
                                List.of("ctx-win-jdk21-dev"),
                                ValidationStatus.SIMULATED, ValidationBuildOutcome.SUCCESS,
                                "test", "simulated", "21", "3.9.11", "Windows 11",
                                List.of("dev"), List.of("prod"),
                                Instant.parse("2026-12-24T10:05:13Z"), Instant.parse("2026-12-24T10:05:13Z"),
                                50L, null, false,
                                "", "", "Docker unavailable; simulated static check", List.of("Simulated only")
                        ),
                        new RepresentativeValidationResult(
                                "ctx-extra", "group-3", "sha256-cccc777788889999",
                                List.of("ctx-extra"),
                                ValidationStatus.NOT_PERFORMED, ValidationBuildOutcome.TIMEOUT,
                                "verify", "mvn verify", "21", "3.9.11", "Linux",
                                List.of(), List.of(),
                                null, null, 0L, null, true,
                                "", "", "Docker execution timed out", List.of("Timed out")
                        )
                )
        );

        FinalAnalysisReportResponse report = new FinalAnalysisReportResponse(
                "analysis-rich-1",
                "proj-1",
                Instant.parse("2026-12-24T10:06:00Z"),
                "VALIDATION_FAILED",
                new ProjectSummaryDto("demo-service", "Sample Maven project",
                        "https://github.com/acme/demo-service", "acme", "demo-service", "main", "abcdef1234567890"),
                new UpgradeProposal("com.fasterxml.jackson.core", "jackson-databind", "2.15.2", "2.17.2", "jar", ""),
                List.of(),
                new DependencyGraphsSectionDto(List.of(beforeGraph), List.of(afterGraph)),
                List.of(comparison),
                signatures,
                reduction,
                validationSummary,
                List.of(new DiscoveryDiagnostic("pom.xml", "WARN", "Diagnostic containing " + leakedToken)),
                List.of("Representative validation does not prove every member context passes."),
                List.of("Investigate DemoTest failure in ctx-linux-jdk21-prod.")
        );

        byte[] pdfBytes = pdfReportService.generatePdf(new PdfReportSource(report, discovery, List.of(ctxLinux21, ctxWin21, ctxLinux17)));
        assertTrue(pdfBytes.length > 2000);

        try (PDDocument document = Loader.loadPDF(pdfBytes)) {
            assertTrue(document.getNumberOfPages() >= 4, "Rich report should span multiple pages");
            String text = new PDFTextStripper().getText(document);
            assertTrue(text.contains("analysis-rich-1"));
            assertTrue(text.contains("VALIDATION_FAILED"));
            assertTrue(text.contains("ctx-linux-jdk21-prod"));
            assertTrue(text.contains("ctx-win-jdk21-dev"));
            assertTrue(text.contains("ACTUAL"));
            assertTrue(text.contains("SIMULATED"));
            assertTrue(text.contains("NOT_PERFORMED"));
            assertTrue(text.contains("33.33%"));
            assertFalse(text.contains(leakedToken), "GitHub token must be redacted from PDF output");
        }
    }

    @Test
    void handlesLargeDependencyGraphWithoutCrashingOrOverflowing() throws Exception {
        DependencyNodeInfo root = new DependencyNodeInfo(
                "com.acme:large-app:jar:1.0.0", "com.acme", "large-app", "1.0.0",
                "jar", "", "compile", false, true, 0, true, false, false,
                List.of(), List.of(), null
        );
        List<DependencyNodeInfo> nodes = new ArrayList<>();
        List<DependencyEdgeInfo> edges = new ArrayList<>();
        nodes.add(root);

        for (int i = 1; i <= 50; i++) {
            boolean direct = i <= 10;
            String parentId = direct ? root.nodeId() : nodes.get((i % 10) + 1).nodeId();
            DependencyNodeInfo dep = new DependencyNodeInfo(
                    "org.lib:module-" + i + ":jar:1." + i + ".0",
                    "org.lib", "module-" + i, "1." + i + ".0",
                    "jar", "", "compile", false, direct, direct ? 1 : 2, true, false, false,
                    List.of(), List.of(), null
            );
            nodes.add(dep);
            edges.add(new DependencyEdgeInfo(
                    parentId, dep.nodeId(), "org.lib", "module-" + i,
                    "1." + i + ".0", "1." + i + ".0", "compile", "compile",
                    false, direct ? 1 : 2, DependencyEdgeOutcome.SELECTED,
                    null, null, List.of(parentId, dep.nodeId()), null
            ));
        }

        ModuleDependencyGraph largeModule = new ModuleDependencyGraph(
                "pom.xml", root.nodeId(), ResolutionStatus.SUCCESS,
                nodes, edges, List.of(), List.of(), List.of()
        );
        ContextGraphDto largeGraph = new ContextGraphDto(
                "ctx-large", ResolutionStatus.SUCCESS, EffectiveModelStatus.SUCCESS,
                List.of("default"), List.of(largeModule), List.of(), null
        );

        FinalAnalysisReportResponse report = new FinalAnalysisReportResponse(
                "analysis-large-1",
                "proj-large-1",
                Instant.parse("2026-12-24T11:00:00Z"),
                "READY_FOR_REVIEW",
                new ProjectSummaryDto("large-app", "Large graph test",
                        "https://github.com/acme/large-app", "acme", "large-app", "main", "1234567890abcdef"),
                new UpgradeProposal("org.lib", "module-1", "1.1.0", "2.0.0", "jar", ""),
                List.of(),
                new DependencyGraphsSectionDto(List.of(largeGraph), List.of(largeGraph)),
                List.of(),
                List.of(),
                null,
                null,
                List.of(),
                List.of(),
                List.of()
        );

        byte[] pdfBytes = pdfReportService.generatePdf(report);
        try (PDDocument document = Loader.loadPDF(pdfBytes)) {
            assertTrue(document.getNumberOfPages() >= 3);
            String text = new PDFTextStripper().getText(document);
            assertTrue(text.contains("analysis-large-1"));
            assertTrue(text.contains("4. Before-and-After Dependency Graph Analysis"));
            assertTrue(text.contains("Showing"));
        }
    }
}
