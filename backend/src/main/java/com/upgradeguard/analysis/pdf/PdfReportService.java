package com.upgradeguard.analysis.pdf;

import com.upgradeguard.analysis.dto.ContextComparisonDto;
import com.upgradeguard.analysis.dto.ContextGraphDto;
import com.upgradeguard.analysis.dto.FinalAnalysisReportResponse;
import com.upgradeguard.analysis.dto.ParentPomInfoDto;
import com.upgradeguard.analysis.dto.ProjectDiscoveryResponse;
import com.upgradeguard.analysis.dto.ValidationSummaryDto;
import com.upgradeguard.analysis.pdf.PdfDocumentLayout.KpiCard;
import com.upgradeguard.dependency.discovery.DependencyDeclaration;
import com.upgradeguard.dependency.discovery.DiscoveryDiagnostic;
import com.upgradeguard.dependency.discovery.ImportedBom;
import com.upgradeguard.dependency.discovery.ManagedDependency;
import com.upgradeguard.dependency.discovery.MavenBuildContext;
import com.upgradeguard.dependency.discovery.MavenProfileDefinition;
import com.upgradeguard.dependency.graph.DependencyConflictInfo;
import com.upgradeguard.dependency.graph.DependencyNodeInfo;
import com.upgradeguard.dependency.graph.ModuleDependencyGraph;
import com.upgradeguard.dependency.graph.UnresolvedArtifactInfo;
import com.upgradeguard.dependency.reduction.ContextGroup;
import com.upgradeguard.dependency.reduction.ContextReductionResult;
import com.upgradeguard.dependency.signature.ImpactSignature;
import com.upgradeguard.dependency.upgrade.AppliedUpgradeModification;
import com.upgradeguard.dependency.upgrade.RelationshipChange;
import com.upgradeguard.dependency.upgrade.UpgradeProposal;
import com.upgradeguard.dependency.upgrade.VersionChange;
import com.upgradeguard.dependency.validation.RepresentativeValidationResult;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.springframework.stereotype.Service;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Generates professional, multi-page A4 PDF reports from UpgradeGuard's
 * consolidated analysis report model in memory.
 */
@Service
public class PdfReportService {

    private static final DateTimeFormatter ISO_DATE_TIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss 'UTC'").withZone(ZoneOffset.UTC);

    private final PdfChartRenderer chartRenderer = new PdfChartRenderer();

    public byte[] generatePdf(FinalAnalysisReportResponse report) throws IOException {
        return generatePdf(PdfReportSource.fromReportOnly(report));
    }

    public byte[] generatePdf(PdfReportSource source) throws IOException {
        Objects.requireNonNull(source, "PdfReportSource must not be null");
        FinalAnalysisReportResponse report = source.report();

        try (PDDocument document = new PDDocument();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {

            try (PdfDocumentLayout layout = new PdfDocumentLayout(
                    document,
                    "UpgradeGuard - Dependency Upgrade Risk Analysis",
                    safeStr(report.analysisId(), "N/A")
            )) {
                renderCoverAndExecutiveSummary(layout, source);
                renderProjectAndDependencyOverview(layout, source);
                renderBuildContextAnalysis(layout, source);
                renderBeforeAfterDependencyGraphs(layout, source);
                renderUpgradeImpactAnalysis(layout, source);
                renderImpactSignatureAnalysis(layout, source);
                renderContextReduction(layout, source);
                renderMavenValidationResults(layout, source);
                renderRecommendationsAndLimitations(layout, source);
                layout.stampHeadersAndFooters();
            }

            document.save(out);
            return out.toByteArray();
        }
    }

    private void renderCoverAndExecutiveSummary(PdfDocumentLayout layout, PdfReportSource source)
            throws IOException {
        FinalAnalysisReportResponse report = source.report();
        FinalAnalysisReportResponse.ProjectSummaryDto project = report.project();
        UpgradeProposal proposal = report.proposal();
        ContextReductionResult reduction = report.reduction();
        ValidationSummaryDto valSummary = report.validationSummary();

        Color statusColor = resolveStatusColor(report.overallStatus());
        layout.drawCoverBanner(
                "UpgradeGuard",
                "Dependency Upgrade Risk Analysis Report",
                safeStr(report.overallStatus(), "UNKNOWN"),
                statusColor
        );

        String targetCoord = proposal == null
                ? "Not available"
                : proposal.groupId() + ":" + proposal.artifactId();
        String currentVer = proposal == null ? "Not available" : safeStr(proposal.currentVersion(), "Not specified");
        String proposedVer = proposal == null ? "Not available" : safeStr(proposal.proposedVersion(), "Not available");

        layout.drawKeyValueTable(List.of(
                new String[]{"Repository Name", project == null ? "Not available" : safeStr(project.name(), "Not available")},
                new String[]{"GitHub URL", project == null ? "Not available" : safeStr(project.repositoryUrl(), "Not available")},
                new String[]{"Commit SHA Analysed", project == null ? "Not available" : safeStr(project.commitSha(), "Not available")},
                new String[]{"Analysis ID", safeStr(report.analysisId(), "Not available")},
                new String[]{"Analysis Date", report.generatedAt() == null ? "Not available" : ISO_DATE_TIME.format(report.generatedAt())},
                new String[]{"Target Dependency", targetCoord},
                new String[]{"Original Version", currentVer},
                new String[]{"Proposed Version", proposedVer},
                new String[]{"Overall Status", safeStr(report.overallStatus(), "Not available")}
        ));

        layout.drawSubHeading("Executive Summary");
        int totalContexts = resolveTotalContextCount(source);
        int distinctSigs = reduction != null ? reduction.distinctSignatureCount()
                : (report.signatures() == null ? 0 : (int) report.signatures().stream()
                .map(ImpactSignature::signatureHash).distinct().count());
        int repCount = reduction != null ? reduction.representativeContextCount() : 0;
        int actualCompleted = valSummary != null ? valSummary.actualCount() : 0;

        layout.drawParagraph(String.format(
                "UpgradeGuard analysed %s across %d supported build context(s), producing %d distinct impact signature(s) "
                        + "and selecting %d deterministic representative context(s) for validation. "
                        + "Actual isolated Docker Maven builds completed for %d representative(s).",
                targetCoord, totalContexts, distinctSigs, repCount, actualCompleted
        ));

        int passed = valSummary != null ? valSummary.passedCount() : 0;
        int failed = valSummary != null ? valSummary.failedCount() : 0;
        int timedOut = valSummary != null ? valSummary.timedOutCount() : 0;
        int notPerformed = valSummary != null ? valSummary.notPerformedCount() : 0;

        layout.drawKpiRow(List.of(
                new KpiCard("Build Contexts", String.valueOf(totalContexts), PdfTheme.NAVY, PdfTheme.NAVY_LIGHT),
                new KpiCard("Distinct Signatures", String.valueOf(distinctSigs), PdfTheme.BLUE, PdfTheme.BLUE_LIGHT),
                new KpiCard("Representatives", String.valueOf(repCount), PdfTheme.GREEN, PdfTheme.GREEN_LIGHT),
                new KpiCard("ACTUAL Builds", String.valueOf(actualCompleted), PdfTheme.BLUE, PdfTheme.BLUE_LIGHT)
        ));

        layout.drawKpiRow(List.of(
                new KpiCard("Validation Passed", String.valueOf(passed), PdfTheme.GREEN, PdfTheme.GREEN_LIGHT),
                new KpiCard("Validation Failed", String.valueOf(failed), PdfTheme.RED, PdfTheme.RED_LIGHT),
                new KpiCard("Timed Out", String.valueOf(timedOut), PdfTheme.RED, PdfTheme.RED_LIGHT),
                new KpiCard("Not Performed", String.valueOf(notPerformed), PdfTheme.TEXT_MUTED, PdfTheme.ROW_ALT)
        ));

        chartRenderer.drawValidationOutcomeChart(layout, valSummary);
    }

    private void renderProjectAndDependencyOverview(PdfDocumentLayout layout, PdfReportSource source)
            throws IOException {
        layout.drawSectionHeading("2. Project and Dependency Overview");
        FinalAnalysisReportResponse report = source.report();
        FinalAnalysisReportResponse.ProjectSummaryDto project = report.project();
        ProjectDiscoveryResponse discovery = source.discovery();

        layout.drawKeyValueTable(List.of(
                new String[]{"Project ID", safeStr(report.projectId(), "Not available")},
                new String[]{"Owner / Repository", project == null ? "Not available"
                        : safeStr(project.owner(), "-") + " / " + safeStr(project.repository(), "-")},
                new String[]{"Default Branch", project == null ? "Not available" : safeStr(project.defaultBranch(), "Not available")},
                new String[]{"Description", project == null ? "Not available" : safeStr(project.description(), "Not available")},
                new String[]{"Maven Modules Discovered", discovery == null ? "Not available"
                        : (discovery.mavenPomFiles().isEmpty() ? "None" : String.join(", ", discovery.mavenPomFiles()))}
        ));

        if (discovery != null && !discovery.parentPoms().isEmpty()) {
            layout.drawSubHeading("Parent POM Declarations");
            List<List<String>> parentRows = new ArrayList<>();
            for (ParentPomInfoDto p : discovery.parentPoms()) {
                parentRows.add(List.of(
                        safeStr(p.sourceFile(), "-"),
                        safeStr(p.groupId(), "-") + ":" + safeStr(p.artifactId(), "-"),
                        safeStr(p.version(), "-"),
                        safeStr(p.relativePath(), "default")
                ));
            }
            layout.drawTable(
                    List.of("Module POM", "Parent Coordinate", "Version", "Relative Path"),
                    parentRows,
                    new float[]{0.28f, 0.36f, 0.16f, 0.20f}
            );
        }

        if (discovery != null && !discovery.directDependencies().isEmpty()) {
            layout.drawSubHeading("Discovered Dependency Declarations (" + discovery.directDependencies().size() + ")");
            List<List<String>> depRows = new ArrayList<>();
            for (DependencyDeclaration d : discovery.directDependencies()) {
                depRows.add(List.of(
                        safeStr(d.sourceFile(), "-"),
                        d.groupId() + ":" + d.artifactId(),
                        safeStr(d.version(), "managed/unresolved"),
                        safeStr(d.scope(), "compile"),
                        safeStr(d.declarationType(), "-")
                ));
            }
            layout.drawTable(
                    List.of("POM", "Coordinate", "Version", "Scope", "Origin"),
                    depRows,
                    new float[]{0.22f, 0.36f, 0.16f, 0.12f, 0.14f}
            );
        } else {
            layout.drawMutedNote("Direct dependency declarations: Not available in discovery metadata.");
        }

        if (discovery != null && (!discovery.importedBoms().isEmpty() || !discovery.managedDependencies().isEmpty())) {
            layout.drawSubHeading("Imported BOMs and Managed Dependencies");
            if (!discovery.importedBoms().isEmpty()) {
                List<List<String>> bomRows = new ArrayList<>();
                for (ImportedBom bom : discovery.importedBoms()) {
                    bomRows.add(List.of(
                            safeStr(bom.importingPom(), "-"),
                            bom.groupId() + ":" + bom.artifactId(),
                            safeStr(bom.version(), "-")
                    ));
                }
                layout.drawTable(
                        List.of("Importing POM", "BOM Coordinate", "Version"),
                        bomRows,
                        new float[]{0.30f, 0.50f, 0.20f}
                );
            }
            if (!discovery.managedDependencies().isEmpty()) {
                int limit = Math.min(25, discovery.managedDependencies().size());
                List<List<String>> mgmtRows = new ArrayList<>();
                for (int i = 0; i < limit; i++) {
                    ManagedDependency m = discovery.managedDependencies().get(i);
                    mgmtRows.add(List.of(
                            safeStr(m.sourceFile(), "-"),
                            m.groupId() + ":" + m.artifactId(),
                            safeStr(m.version(), "-"),
                            safeStr(m.managementSource(), "-")
                    ));
                }
                layout.drawTable(
                        List.of("POM", "Managed Coordinate", "Version", "Source"),
                        mgmtRows,
                        new float[]{0.22f, 0.42f, 0.16f, 0.20f}
                );
                if (discovery.managedDependencies().size() > limit) {
                    layout.drawMutedNote("Showing " + limit + " of " + discovery.managedDependencies().size()
                            + " managed dependencies.");
                }
            }
        }

        if (discovery != null && !discovery.profiles().isEmpty()) {
            layout.drawSubHeading("Discovered Maven Profiles (" + discovery.profiles().size() + ")");
            List<List<String>> profRows = new ArrayList<>();
            for (MavenProfileDefinition p : discovery.profiles()) {
                profRows.add(List.of(
                        safeStr(p.sourceFile(), "-"),
                        safeStr(p.profileId(), "-"),
                        p.activeByDefault() ? "Yes" : "No",
                        summarizeActivation(p)
                ));
            }
            layout.drawTable(
                    List.of("POM", "Profile ID", "Default", "Activation Condition"),
                    profRows,
                    new float[]{0.22f, 0.24f, 0.10f, 0.44f}
            );
        } else {
            layout.drawMutedNote("Discovered Maven profiles: Not available or none declared.");
        }
    }

    private void renderBuildContextAnalysis(PdfDocumentLayout layout, PdfReportSource source) throws IOException {
        layout.drawSectionHeading("3. Build Context Analysis");
        FinalAnalysisReportResponse report = source.report();
        List<MavenBuildContext> contexts = source.buildContexts();

        Map<String, String> modelStatusByCtx = new LinkedHashMap<>();
        Map<String, List<String>> activeProfilesByCtx = new LinkedHashMap<>();
        if (report.dependencyGraphs() != null && report.dependencyGraphs().beforeGraphs() != null) {
            for (ContextGraphDto g : report.dependencyGraphs().beforeGraphs()) {
                String statusStr = g.effectiveModelStatus() != null
                        ? g.effectiveModelStatus().name()
                        : (g.status() != null ? g.status().name() : "UNKNOWN");
                modelStatusByCtx.put(g.contextId(), statusStr);
                activeProfilesByCtx.put(g.contextId(), g.activeProfileIds());
            }
        }

        if (!contexts.isEmpty()) {
            List<List<String>> rows = new ArrayList<>();
            for (MavenBuildContext ctx : contexts) {
                String osLabel = safeStr(ctx.osName(), safeStr(ctx.osFamily(), "Not specified"));
                List<String> profiles = !ctx.activeProfiles().isEmpty()
                        ? new ArrayList<>(ctx.activeProfiles())
                        : activeProfilesByCtx.getOrDefault(ctx.contextId(), List.of());
                String propsSummary = formatPropertiesSummary(ctx);
                String modelStatus = modelStatusByCtx.getOrDefault(ctx.contextId(), "Not available");

                rows.add(List.of(
                        safeStr(ctx.contextId(), "-"),
                        safeStr(ctx.jdkVersion(), "-"),
                        osLabel,
                        profiles.isEmpty() ? "None" : String.join(", ", profiles),
                        propsSummary,
                        modelStatus
                ));
            }
            layout.drawTable(
                    List.of("Context ID", "JDK", "Operating System", "Active Profiles", "Activation Props", "Model Status"),
                    rows,
                    new float[]{0.17f, 0.10f, 0.16f, 0.21f, 0.23f, 0.13f}
            );
            chartRenderer.drawContextDistributionChart(layout, contexts);
        } else if (report.comparisons() != null && !report.comparisons().isEmpty()) {
            List<List<String>> rows = new ArrayList<>();
            for (ContextComparisonDto cmp : report.comparisons()) {
                rows.add(List.of(
                        safeStr(cmp.contextId(), "-"),
                        "Not available",
                        "Not available",
                        cmp.activeProfileIds().isEmpty() ? "None" : String.join(", ", cmp.activeProfileIds()),
                        "Not available",
                        modelStatusByCtx.getOrDefault(cmp.contextId(), String.valueOf(cmp.beforeStatus()))
                ));
            }
            layout.drawTable(
                    List.of("Context ID", "JDK", "Operating System", "Active Profiles", "Activation Props", "Model Status"),
                    rows,
                    new float[]{0.17f, 0.10f, 0.16f, 0.21f, 0.23f, 0.13f}
            );
        } else {
            layout.drawMutedNote("Build contexts: Not available.");
        }
    }

    private void renderBeforeAfterDependencyGraphs(PdfDocumentLayout layout, PdfReportSource source)
            throws IOException {
        layout.drawSectionHeading("4. Before-and-After Dependency Graph Analysis");
        FinalAnalysisReportResponse report = source.report();

        List<ContextGraphDto> beforeGraphs = report.dependencyGraphs() == null
                ? List.of() : safeList(report.dependencyGraphs().beforeGraphs());
        List<ContextGraphDto> afterGraphs = report.dependencyGraphs() == null
                ? List.of() : safeList(report.dependencyGraphs().afterGraphs());

        ContextGraphDto primaryBefore = pickPrimaryGraph(beforeGraphs, report.comparisons());
        ContextGraphDto primaryAfter = findMatchingGraph(afterGraphs,
                primaryBefore == null ? null : primaryBefore.contextId());
        ContextComparisonDto primaryCmp = findMatchingComparison(report.comparisons(),
                primaryBefore == null ? null : primaryBefore.contextId());

        chartRenderer.drawBeforeAfterDependencyGraph(layout, primaryBefore, primaryAfter, primaryCmp);

        // Summary table of resolved nodes per context (before vs after)
        if (!beforeGraphs.isEmpty() || !afterGraphs.isEmpty()) {
            layout.drawSubHeading("Resolved Graph Summary by Context");
            List<List<String>> summaryRows = new ArrayList<>();
            for (ContextGraphDto bg : beforeGraphs) {
                ContextGraphDto ag = findMatchingGraph(afterGraphs, bg.contextId());
                int beforeNodes = countNodes(bg);
                int afterNodes = countNodes(ag);
                int beforeConflicts = countConflicts(bg);
                int afterConflicts = countConflicts(ag);
                summaryRows.add(List.of(
                        bg.contextId(),
                        String.valueOf(bg.status()),
                        String.valueOf(beforeNodes),
                        ag == null ? "Not available" : String.valueOf(ag.status()),
                        ag == null ? "-" : String.valueOf(afterNodes),
                        beforeConflicts + " -> " + afterConflicts
                ));
            }
            layout.drawTable(
                    List.of("Context ID", "Before Status", "Before Nodes", "After Status", "After Nodes", "Conflicts"),
                    summaryRows,
                    new float[]{0.24f, 0.16f, 0.13f, 0.16f, 0.13f, 0.18f}
            );
        }

        // Detailed dependency changes across contexts
        if (report.comparisons() != null && !report.comparisons().isEmpty()) {
            List<List<String>> changeRows = new ArrayList<>();
            List<List<String>> conflictRows = new ArrayList<>();

            for (ContextComparisonDto cmp : report.comparisons()) {
                for (DependencyNodeInfo n : cmp.addedDependencies()) {
                    changeRows.add(List.of(cmp.contextId(), "ADDED", n.groupId() + ":" + n.artifactId(),
                            "- -> " + n.version(), n.scope(), n.optional() ? "opt" : "req"));
                }
                for (DependencyNodeInfo n : cmp.removedDependencies()) {
                    changeRows.add(List.of(cmp.contextId(), "REMOVED", n.groupId() + ":" + n.artifactId(),
                            n.version() + " -> -", n.scope(), n.optional() ? "opt" : "req"));
                }
                for (VersionChange vc : cmp.upgradedDependencies()) {
                    changeRows.add(List.of(cmp.contextId(), "UPGRADED", vc.groupId() + ":" + vc.artifactId(),
                            safeStr(vc.beforeVersion(), "-") + " -> " + safeStr(vc.afterVersion(), "-"),
                            safeStr(vc.beforeScope(), "-") + " -> " + safeStr(vc.afterScope(), "-"),
                            vc.afterDirect() ? "direct" : "transitive"));
                }
                for (VersionChange vc : cmp.downgradedDependencies()) {
                    changeRows.add(List.of(cmp.contextId(), "DOWNGRADED", vc.groupId() + ":" + vc.artifactId(),
                            safeStr(vc.beforeVersion(), "-") + " -> " + safeStr(vc.afterVersion(), "-"),
                            safeStr(vc.beforeScope(), "-") + " -> " + safeStr(vc.afterScope(), "-"),
                            vc.afterDirect() ? "direct" : "transitive"));
                }
                for (VersionChange vc : cmp.otherVersionOrScopeChanges()) {
                    changeRows.add(List.of(cmp.contextId(), "SCOPE/DIRECT", vc.groupId() + ":" + vc.artifactId(),
                            safeStr(vc.beforeVersion(), "-") + " -> " + safeStr(vc.afterVersion(), "-"),
                            safeStr(vc.beforeScope(), "-") + " -> " + safeStr(vc.afterScope(), "-"),
                            vc.beforeDirect() + " -> " + vc.afterDirect()));
                }
                for (RelationshipChange rc : cmp.relationshipChanges()) {
                    if (!"DEPENDENCY_ADDED".equals(rc.changeType()) && !"DEPENDENCY_REMOVED".equals(rc.changeType())) {
                        changeRows.add(List.of(cmp.contextId(), rc.changeType(), rc.artifactKey(),
                                safeStr(rc.detail(), "-"), "-", "-"));
                    }
                }
                for (DependencyConflictInfo c : cmp.potentialConflicts()) {
                    conflictRows.add(List.of(cmp.contextId(), c.artifactKey(),
                            safeStr(c.selectedVersion(), "-"), safeStr(c.omittedVersion(), "-"),
                            safeStr(c.reason(), "-")));
                }
            }

            layout.drawSubHeading("Dependency Additions, Removals, Version, Scope & Relationship Changes");
            layout.drawTable(
                    List.of("Context", "Change", "Artifact", "Version / Detail", "Scope", "Classification"),
                    changeRows,
                    new float[]{0.14f, 0.13f, 0.25f, 0.22f, 0.14f, 0.12f}
            );

            if (!conflictRows.isEmpty()) {
                layout.drawSubHeading("Mediation Conflicts Identified");
                layout.drawTable(
                        List.of("Context", "Artifact Key", "Selected", "Omitted", "Mediation Reason"),
                        conflictRows,
                        new float[]{0.16f, 0.26f, 0.12f, 0.12f, 0.34f}
                );
            }
        }
    }

    private void renderUpgradeImpactAnalysis(PdfDocumentLayout layout, PdfReportSource source) throws IOException {
        layout.drawSectionHeading("5. Upgrade Impact Analysis");
        FinalAnalysisReportResponse report = source.report();

        layout.drawCalloutBox(
                "Distinction Between Dependency Changes, Potential Risks, and Actual Failures",
                "A dependency version change or Maven mediation event is a factual graph change, not automatically "
                        + "a compatibility conflict. Source/API compatibility and runtime behavior are only verified "
                        + "when actual Maven builds execute (Section 8).",
                PdfTheme.BLUE,
                PdfTheme.BLUE_LIGHT
        );

        if (report.upgradeOrigins() != null && !report.upgradeOrigins().isEmpty()) {
            layout.drawSubHeading("Upgrade Declaration Origin & Applied Modifications");
            List<List<String>> originRows = new ArrayList<>();
            for (AppliedUpgradeModification mod : report.upgradeOrigins()) {
                originRows.add(List.of(
                        safeStr(mod.sourceFile(), "-"),
                        String.valueOf(mod.originType()),
                        safeStr(mod.locationDetail(), "-"),
                        safeStr(mod.previousValue(), "-") + " -> " + safeStr(mod.newValue(), "-"),
                        mod.applied() ? "Applied" : "Not Applied"
                ));
            }
            layout.drawTable(
                    List.of("POM File", "Origin Type", "Location", "Version Change", "Status"),
                    originRows,
                    new float[]{0.18f, 0.20f, 0.28f, 0.22f, 0.12f}
            );
        }

        if (report.comparisons() != null && !report.comparisons().isEmpty()) {
            layout.drawSubHeading("Configuration-Specific Impact Breakdown");
            List<List<String>> impactRows = new ArrayList<>();
            List<List<String>> unresolvedRows = new ArrayList<>();
            for (ContextComparisonDto cmp : report.comparisons()) {
                int changesCount = cmp.addedDependencies().size() + cmp.removedDependencies().size()
                        + cmp.upgradedDependencies().size() + cmp.downgradedDependencies().size()
                        + cmp.otherVersionOrScopeChanges().size();
                impactRows.add(List.of(
                        cmp.contextId(),
                        cmp.beforeStatus() + " -> " + cmp.afterStatus(),
                        changesCount + " change(s) / " + cmp.unchangedDependencyCoordinates().size() + " unchanged",
                        String.valueOf(cmp.potentialConflicts().size()),
                        cmp.hasResolutionFailures() ? safeStr(cmp.failureSummary(), "Resolution failed") : "None"
                ));

                for (UnresolvedArtifactInfo u : cmp.beforeUnresolvedArtifacts()) {
                    unresolvedRows.add(List.of(cmp.contextId(), "BEFORE", u.coordinate(), safeStr(u.reason(), "-")));
                }
                for (UnresolvedArtifactInfo u : cmp.afterUnresolvedArtifacts()) {
                    unresolvedRows.add(List.of(cmp.contextId(), "AFTER", u.coordinate(), safeStr(u.reason(), "-")));
                }
            }
            layout.drawTable(
                    List.of("Context ID", "Graph Status", "Observed Changes", "Conflicts", "Resolution Failures"),
                    impactRows,
                    new float[]{0.18f, 0.18f, 0.24f, 0.10f, 0.30f}
            );

            if (!unresolvedRows.isEmpty()) {
                layout.drawSubHeading("Unresolved Artifacts");
                layout.drawTable(
                        List.of("Context ID", "Phase", "Coordinate", "Failure Reason"),
                        unresolvedRows,
                        new float[]{0.18f, 0.10f, 0.30f, 0.42f}
                );
            }
        }

        if (report.diagnostics() != null && !report.diagnostics().isEmpty()) {
            layout.drawSubHeading("Diagnostics (" + report.diagnostics().size() + ")");
            int limit = Math.min(20, report.diagnostics().size());
            List<List<String>> diagRows = new ArrayList<>();
            for (int i = 0; i < limit; i++) {
                DiscoveryDiagnostic d = report.diagnostics().get(i);
                diagRows.add(List.of(
                        safeStr(d.severity(), "INFO"),
                        safeStr(d.sourceFile(), "-"),
                        safeStr(d.message(), "-")
                ));
            }
            layout.drawTable(
                    List.of("Severity", "Source", "Diagnostic Message"),
                    diagRows,
                    new float[]{0.12f, 0.24f, 0.64f}
            );
            if (report.diagnostics().size() > limit) {
                layout.drawMutedNote("Showing " + limit + " of " + report.diagnostics().size() + " diagnostics.");
            }
        }
    }

    private void renderImpactSignatureAnalysis(PdfDocumentLayout layout, PdfReportSource source) throws IOException {
        layout.drawSectionHeading("6. Impact Signature Analysis");
        FinalAnalysisReportResponse report = source.report();
        List<ImpactSignature> signatures = safeList(report.signatures());
        ContextReductionResult reduction = report.reduction();

        layout.drawCalloutBox(
                "Impact Signature Equivalence Scope",
                "Each deterministic SHA-256 impact signature summarizes the dependency-graph impact dimensions "
                        + "(resolution statuses, unresolved artifacts, added/removed dependencies, version/scope/directness "
                        + "changes, relationship changes, and mediation conflicts). Matching signatures do NOT establish "
                        + "complete compiler, plugin, or runtime equivalence.",
                PdfTheme.NAVY,
                PdfTheme.NAVY_LIGHT
        );

        Map<String, String> groupByContext = new LinkedHashMap<>();
        if (reduction != null) {
            for (ContextGroup g : reduction.groups()) {
                for (String member : g.memberContextIds()) {
                    groupByContext.put(member, g.groupId());
                }
            }
        }

        if (!signatures.isEmpty()) {
            List<List<String>> sigRows = new ArrayList<>();
            for (ImpactSignature sig : signatures) {
                String shortHash = sig.signatureHash() != null && sig.signatureHash().length() > 16
                        ? sig.signatureHash().substring(0, 16) + "..."
                        : safeStr(sig.signatureHash(), "-");
                String statusStr = sig.payload() != null
                        ? sig.payload().beforeStatus() + " -> " + sig.payload().afterStatus()
                        : "GENERATED";
                sigRows.add(List.of(
                        sig.contextId(),
                        shortHash,
                        statusStr,
                        groupByContext.getOrDefault(sig.contextId(), "-")
                ));
            }
            layout.drawTable(
                    List.of("Context ID", "Signature ID (SHA-256)", "Resolution Status", "Signature Group"),
                    sigRows,
                    new float[]{0.26f, 0.30f, 0.24f, 0.20f}
            );
        } else {
            layout.drawMutedNote("Impact signatures: Not available.");
        }

        chartRenderer.drawSignatureGroupingChart(layout, reduction);
    }

    private void renderContextReduction(PdfDocumentLayout layout, PdfReportSource source) throws IOException {
        layout.drawSectionHeading("7. Coverage-Preserving Build-Context Reduction");
        ContextReductionResult reduction = source.report().reduction();

        if (reduction == null) {
            layout.drawMutedNote("Build-context reduction results: Not available.");
            return;
        }

        int orig = reduction.originalContextCount();
        int rep = reduction.representativeContextCount();
        int avoided = reduction.reductionCount();
        double pct = reduction.reductionPercentage();

        layout.drawParagraph(String.format(
                "Formula: Reduction Percentage = ((Original Context Count - Representative Context Count) / "
                        + "Original Context Count) x 100 = ((%d - %d) / %d) x 100 = %.2f%% (%d redundant validation(s) avoided).",
                orig, rep, Math.max(1, orig), pct, avoided
        ));

        chartRenderer.drawContextReductionChart(layout, reduction);

        List<List<String>> groupRows = new ArrayList<>();
        for (ContextGroup g : reduction.groups()) {
            groupRows.add(List.of(
                    g.groupId(),
                    String.join(", ", g.memberContextIds()),
                    g.representativeContextId(),
                    safeStr(g.representativeSelectionReason(), "SELECTED")
            ));
        }
        layout.drawTable(
                List.of("Signature Group", "Original Contexts", "Selected Representative", "Selection Status"),
                groupRows,
                new float[]{0.14f, 0.38f, 0.24f, 0.24f}
        );

        layout.drawCalloutBox(
                "Coverage Preservation Scope",
                "This reduction preserves coverage across all distinct generated dependency-impact signatures. "
                        + "It does not guarantee identical compiler, plugin, OS-native, or runtime behavior across grouped contexts.",
                PdfTheme.AMBER,
                PdfTheme.AMBER_LIGHT
        );
    }

    private void renderMavenValidationResults(PdfDocumentLayout layout, PdfReportSource source) throws IOException {
        layout.drawSectionHeading("8. Maven Validation Results");
        ValidationSummaryDto summary = source.report().validationSummary();

        if (summary == null || summary.results().isEmpty()) {
            layout.drawMutedNote("Maven validation results: Not available.");
            return;
        }

        chartRenderer.drawValidationOutcomeChart(layout, summary);

        List<List<String>> valRows = new ArrayList<>();
        for (RepresentativeValidationResult r : summary.results()) {
            String execId = safeStr(r.groupId(), "-") + " / " + safeStr(r.contextId(), "-");
            String durationStr = r.durationMs() > 0 ? r.durationMs() + " ms" : "N/A";
            String diag = safeStr(r.reason(), "-");
            if (r.stderr() != null && !r.stderr().isBlank()) {
                diag = diag + " | stderr: " + truncate(r.stderr(), 120);
            }
            valRows.add(List.of(
                    execId,
                    safeStr(r.contextId(), "-"),
                    safeStr(r.goal(), "N/A"),
                    String.valueOf(r.validationStatus()),
                    String.valueOf(r.buildOutcome()),
                    durationStr,
                    diag
            ));
        }
        layout.drawTable(
                List.of("Execution ID", "Representative", "Goal", "Type", "Outcome", "Duration", "Diagnostics / Reason"),
                valRows,
                new float[]{0.14f, 0.13f, 0.08f, 0.12f, 0.12f, 0.09f, 0.32f}
        );

        if (summary.simulatedCount() > 0 || summary.notPerformedCount() > 0) {
            layout.drawCalloutBox(
                    "Validation Execution Integrity Notice",
                    "ACTUAL results reflect isolated Docker Maven executions. SIMULATED results are static-analysis "
                            + "estimates only, and NOT_PERFORMED indicates Maven execution did not safely run.",
                    PdfTheme.AMBER,
                    PdfTheme.AMBER_LIGHT
            );
        }
    }

    private void renderRecommendationsAndLimitations(PdfDocumentLayout layout, PdfReportSource source)
            throws IOException {
        layout.drawSectionHeading("9. Final Recommendations and Limitations");
        FinalAnalysisReportResponse report = source.report();

        layout.drawSubHeading("Recommendations");
        layout.drawBulletList(report.recommendations(), PdfTheme.BLUE);

        layout.drawSubHeading("Known Analysis & Validation Limitations");
        layout.drawBulletList(report.knownLimitations(), PdfTheme.AMBER);

        layout.drawCalloutBox(
                "Methodology & Limitations Statement",
                "UpgradeGuard combines Maven 3.9.11 effective model building, Apache Maven Resolver (Aether) "
                        + "transitive dependency resolution, deterministic SHA-256 impact signatures, and isolated "
                        + "representative-context validation. Results reflect the analysed commit snapshot and supplied "
                        + "environment matrix; representative equivalence does not prove full behavioral equivalence.",
                PdfTheme.NAVY,
                PdfTheme.NAVY_LIGHT
        );
    }

    private int resolveTotalContextCount(PdfReportSource source) {
        if (!source.buildContexts().isEmpty()) {
            return source.buildContexts().size();
        }
        if (source.report().reduction() != null && source.report().reduction().originalContextCount() > 0) {
            return source.report().reduction().originalContextCount();
        }
        return source.report().comparisons() == null ? 0 : source.report().comparisons().size();
    }

    private Color resolveStatusColor(String overallStatus) {
        if (overallStatus == null) {
            return PdfTheme.TEXT_MUTED;
        }
        return switch (overallStatus) {
            case "READY_FOR_REVIEW" -> PdfTheme.GREEN;
            case "VALIDATION_FAILED", "INCOMPLETE_RESOLUTION" -> PdfTheme.RED;
            case "ATTENTION_REQUIRED" -> PdfTheme.AMBER;
            default -> PdfTheme.BLUE;
        };
    }

    private ContextGraphDto pickPrimaryGraph(
            List<ContextGraphDto> graphs,
            List<ContextComparisonDto> comparisons
    ) {
        if (graphs == null || graphs.isEmpty()) {
            return null;
        }
        if (comparisons != null) {
            for (ContextComparisonDto cmp : comparisons) {
                if (cmp.hasGraphChanges()) {
                    ContextGraphDto match = findMatchingGraph(graphs, cmp.contextId());
                    if (match != null) {
                        return match;
                    }
                }
            }
        }
        return graphs.get(0);
    }

    private ContextGraphDto findMatchingGraph(List<ContextGraphDto> graphs, String contextId) {
        if (graphs == null || contextId == null) {
            return null;
        }
        return graphs.stream()
                .filter(g -> contextId.equals(g.contextId()))
                .findFirst()
                .orElse(null);
    }

    private ContextComparisonDto findMatchingComparison(List<ContextComparisonDto> comparisons, String contextId) {
        if (comparisons == null || contextId == null) {
            return null;
        }
        return comparisons.stream()
                .filter(c -> contextId.equals(c.contextId()))
                .findFirst()
                .orElse(null);
    }

    private int countNodes(ContextGraphDto graph) {
        if (graph == null) {
            return 0;
        }
        return graph.moduleGraphs().stream().mapToInt(m -> m.nodes().size()).sum();
    }

    private int countConflicts(ContextGraphDto graph) {
        if (graph == null) {
            return 0;
        }
        return graph.moduleGraphs().stream().mapToInt(m -> m.conflicts().size()).sum();
    }

    private String summarizeActivation(MavenProfileDefinition p) {
        if (!p.activationPresent()) {
            return "Explicit activation only";
        }
        List<String> parts = new ArrayList<>();
        if (p.jdk() != null) {
            parts.add("jdk=" + p.jdk());
        }
        if (p.osFamily() != null) {
            parts.add("os.family=" + p.osFamily());
        }
        if (p.osName() != null) {
            parts.add("os.name=" + p.osName());
        }
        if (p.osArch() != null) {
            parts.add("os.arch=" + p.osArch());
        }
        if (p.propertyName() != null) {
            parts.add("prop:" + p.propertyName()
                    + (p.propertyValue() != null ? "=" + p.propertyValue() : ""));
        }
        if (p.fileExists() != null) {
            parts.add("file.exists=" + p.fileExists());
        }
        if (p.fileMissing() != null) {
            parts.add("file.missing=" + p.fileMissing());
        }
        return parts.isEmpty() ? "activeByDefault=" + p.activeByDefault() : String.join("; ", parts);
    }

    private String formatPropertiesSummary(MavenBuildContext ctx) {
        List<String> parts = new ArrayList<>();
        if (ctx.userProperties() != null && !ctx.userProperties().isEmpty()) {
            ctx.userProperties().forEach((k, v) -> parts.add("-D" + k + "=" + v));
        }
        if (ctx.systemProperties() != null && !ctx.systemProperties().isEmpty()) {
            ctx.systemProperties().entrySet().stream()
                    .filter(e -> !"java.version".equals(e.getKey())
                            && !"os.name".equals(e.getKey())
                            && !"os.arch".equals(e.getKey())
                            && !"os.version".equals(e.getKey()))
                    .forEach(e -> parts.add(e.getKey() + "=" + e.getValue()));
        }
        return parts.isEmpty() ? "None" : String.join(", ", parts);
    }

    private <T> List<T> safeList(List<T> list) {
        return list == null ? List.of() : list;
    }

    private String safeStr(String value, String fallback) {
        return (value == null || value.isBlank()) ? fallback : value;
    }

    private String truncate(String s, int maxLen) {
        if (s == null) {
            return "";
        }
        return s.length() <= maxLen ? s : s.substring(0, Math.max(1, maxLen - 3)) + "...";
    }
}
