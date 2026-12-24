package com.upgradeguard.analysis.pdf;

import com.upgradeguard.analysis.dto.ContextComparisonDto;
import com.upgradeguard.analysis.dto.ContextGraphDto;
import com.upgradeguard.analysis.dto.ValidationSummaryDto;
import com.upgradeguard.dependency.discovery.MavenBuildContext;
import com.upgradeguard.dependency.graph.DependencyEdgeInfo;
import com.upgradeguard.dependency.graph.DependencyEdgeOutcome;
import com.upgradeguard.dependency.graph.DependencyNodeInfo;
import com.upgradeguard.dependency.graph.ModuleDependencyGraph;
import com.upgradeguard.dependency.reduction.ContextGroup;
import com.upgradeguard.dependency.reduction.ContextReductionResult;
import com.upgradeguard.dependency.upgrade.VersionChange;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;

import java.awt.Color;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Pure vector chart and directed dependency-graph renderer for UpgradeGuard PDF
 * reports using Apache PDFBox {@link PDPageContentStream}.
 *
 * <p>Every chart is drawn strictly from actual report data; when underlying data
 * is absent or empty, a clear "Not available" notice is rendered instead of
 * fabricating visuals.
 */
final class PdfChartRenderer {

    private static final int MAX_GRAPH_DIRECT_NODES = 6;
    private static final int MAX_GRAPH_TRANSITIVE_NODES = 8;

    private final PDType1Font regularFont = PdfTheme.fontRegular();
    private final PDType1Font boldFont = PdfTheme.fontBold();
    private final PDType1Font italicFont = PdfTheme.fontItalic();

    void drawValidationOutcomeChart(PdfDocumentLayout layout, ValidationSummaryDto summary) throws IOException {
        if (summary == null || summary.totalRepresentatives() == 0) {
            layout.drawMutedNote("Validation outcome chart: Not available (no representative validations recorded).");
            return;
        }

        List<BarEntry> bars = List.of(
                new BarEntry("ACTUAL - Passed", summary.passedCount(), PdfTheme.GREEN),
                new BarEntry("ACTUAL - Failed", summary.failedCount(), PdfTheme.RED),
                new BarEntry("ACTUAL - Timed Out", summary.timedOutCount(), PdfTheme.RED),
                new BarEntry("SIMULATED (Static)", summary.simulatedCount(), PdfTheme.AMBER),
                new BarEntry("NOT_PERFORMED", summary.notPerformedCount(), PdfTheme.TEXT_MUTED)
        );
        drawHorizontalBarChart(layout, "Maven Validation Outcomes (Representative Contexts)", bars,
                Math.max(1, summary.totalRepresentatives()));
    }

    void drawContextDistributionChart(PdfDocumentLayout layout, List<MavenBuildContext> contexts) throws IOException {
        if (contexts == null || contexts.isEmpty()) {
            layout.drawMutedNote("Build-context distribution chart: Not available (no context metadata).");
            return;
        }

        Map<String, Integer> byJdk = new TreeMap<>();
        Map<String, Integer> byOs = new TreeMap<>();
        for (MavenBuildContext ctx : contexts) {
            String jdk = (ctx.jdkVersion() == null || ctx.jdkVersion().isBlank()) ? "Unknown JDK" : "JDK " + ctx.jdkVersion();
            byJdk.merge(jdk, 1, Integer::sum);

            String os = (ctx.osName() != null && !ctx.osName().isBlank())
                    ? ctx.osName()
                    : ((ctx.osFamily() != null && !ctx.osFamily().isBlank()) ? ctx.osFamily() : "Unknown OS");
            byOs.merge(os, 1, Integer::sum);
        }

        List<BarEntry> entries = new ArrayList<>();
        for (Map.Entry<String, Integer> e : byJdk.entrySet()) {
            entries.add(new BarEntry(e.getKey(), e.getValue(), PdfTheme.BLUE));
        }
        for (Map.Entry<String, Integer> e : byOs.entrySet()) {
            entries.add(new BarEntry("OS: " + e.getKey(), e.getValue(), PdfTheme.NAVY));
        }
        drawHorizontalBarChart(layout, "Build-Context Distribution by JDK and OS", entries, contexts.size());
    }

    void drawSignatureGroupingChart(PdfDocumentLayout layout, ContextReductionResult reduction) throws IOException {
        if (reduction == null || reduction.groups().isEmpty()) {
            layout.drawMutedNote("Impact signature grouping chart: Not available (no signature groups).");
            return;
        }

        int maxMembers = reduction.groups().stream()
                .mapToInt(ContextGroup::memberCount)
                .max()
                .orElse(1);

        List<BarEntry> bars = new ArrayList<>();
        for (ContextGroup g : reduction.groups()) {
            String label = g.groupId() + " (Rep: " + truncate(g.representativeContextId(), 18) + ")";
            bars.add(new BarEntry(label, g.memberCount(), PdfTheme.BLUE));
        }
        drawHorizontalBarChart(layout, "Impact Signature Groups (Contexts per Group)", bars, maxMembers);
    }

    void drawContextReductionChart(PdfDocumentLayout layout, ContextReductionResult reduction) throws IOException {
        if (reduction == null || reduction.originalContextCount() == 0) {
            layout.drawMutedNote("Context reduction comparison chart: Not available (0 contexts).");
            return;
        }

        int avoided = Math.max(0, reduction.reductionCount());
        List<BarEntry> bars = List.of(
                new BarEntry("Original Contexts", reduction.originalContextCount(), PdfTheme.NAVY),
                new BarEntry("Distinct Signatures", reduction.distinctSignatureCount(), PdfTheme.BLUE),
                new BarEntry("Selected Representatives", reduction.representativeContextCount(), PdfTheme.GREEN),
                new BarEntry("Redundant Runs Avoided", avoided, PdfTheme.AMBER)
        );

        String title = String.format("Coverage-Preserving Context Reduction (%.2f%% Reduced)",
                reduction.reductionPercentage());
        drawVerticalBarChart(layout, title, bars);
    }

    void drawBeforeAfterDependencyGraph(
            PdfDocumentLayout layout,
            ContextGraphDto beforeGraph,
            ContextGraphDto afterGraph,
            ContextComparisonDto comparison
    ) throws IOException {
        if ((beforeGraph == null || beforeGraph.moduleGraphs().isEmpty())
                && (afterGraph == null || afterGraph.moduleGraphs().isEmpty())) {
            layout.drawMutedNote("Directed dependency graph visual: Not available (no resolved module graphs).");
            return;
        }

        ModuleDependencyGraph beforeMod = pickPrimaryModule(beforeGraph);
        ModuleDependencyGraph afterMod = pickPrimaryModule(afterGraph);

        Set<String> addedKeys = new LinkedHashSet<>();
        Set<String> removedKeys = new LinkedHashSet<>();
        Set<String> modifiedKeys = new LinkedHashSet<>();
        if (comparison != null) {
            for (DependencyNodeInfo n : comparison.addedDependencies()) {
                addedKeys.add(n.groupId() + ":" + n.artifactId());
            }
            for (DependencyNodeInfo n : comparison.removedDependencies()) {
                removedKeys.add(n.groupId() + ":" + n.artifactId());
            }
            for (VersionChange vc : comparison.upgradedDependencies()) {
                modifiedKeys.add(vc.groupId() + ":" + vc.artifactId());
            }
            for (VersionChange vc : comparison.downgradedDependencies()) {
                modifiedKeys.add(vc.groupId() + ":" + vc.artifactId());
            }
            for (VersionChange vc : comparison.otherVersionOrScopeChanges()) {
                modifiedKeys.add(vc.groupId() + ":" + vc.artifactId());
            }
        }

        float boxHeight = 250f;
        layout.ensureSpace(boxHeight + 10f);
        float topY = layout.cursorY();
        float bottomY = topY - boxHeight;

        layout.fillRect(PdfTheme.MARGIN_LEFT, bottomY, PdfTheme.CONTENT_WIDTH, boxHeight, PdfTheme.WHITE);
        layout.strokeRect(PdfTheme.MARGIN_LEFT, bottomY, PdfTheme.CONTENT_WIDTH, boxHeight, 0.75f, PdfTheme.BORDER);

        String ctxLabel = beforeGraph != null ? beforeGraph.contextId()
                : (afterGraph != null ? afterGraph.contextId() : "context");
        layout.drawText("Directed Dependency Graph Comparison (Context: " + truncate(ctxLabel, 34) + ")",
                PdfTheme.MARGIN_LEFT + 10f, topY - 15f, boldFont, 9.5f, PdfTheme.NAVY);

        // Legend bar
        float legendY = topY - 29f;
        drawLegendSwatch(layout, PdfTheme.MARGIN_LEFT + 10f, legendY, PdfTheme.TEXT_MUTED, "Unchanged");
        drawLegendSwatch(layout, PdfTheme.MARGIN_LEFT + 82f, legendY, PdfTheme.GREEN, "Added");
        drawLegendSwatch(layout, PdfTheme.MARGIN_LEFT + 136f, legendY, PdfTheme.RED, "Removed");
        drawLegendSwatch(layout, PdfTheme.MARGIN_LEFT + 198f, legendY, PdfTheme.AMBER, "Modified");
        layout.drawText("Solid = Direct | Dashed = Transitive",
                PdfTheme.MARGIN_LEFT + 268f, legendY + 1f, italicFont, 7.5f, PdfTheme.TEXT_MUTED);

        float panelGap = 10f;
        float panelW = (PdfTheme.CONTENT_WIDTH - 20f - panelGap) / 2f;
        float panelH = boxHeight - 46f;
        float panelBottomY = bottomY + 8f;

        drawSingleGraphPanel(layout, PdfTheme.MARGIN_LEFT + 10f, panelBottomY, panelW, panelH,
                "BEFORE UPGRADE", beforeMod, removedKeys, modifiedKeys, true);
        drawSingleGraphPanel(layout, PdfTheme.MARGIN_LEFT + 10f + panelW + panelGap, panelBottomY, panelW, panelH,
                "AFTER UPGRADE", afterMod, addedKeys, modifiedKeys, false);

        layout.advanceY(boxHeight + 8f);
    }

    private void drawSingleGraphPanel(
            PdfDocumentLayout layout,
            float x,
            float y,
            float w,
            float h,
            String title,
            ModuleDependencyGraph module,
            Set<String> primaryHighlightKeys,
            Set<String> modifiedKeys,
            boolean isBeforePanel
    ) throws IOException {
        layout.fillRect(x, y, w, h, PdfTheme.ROW_ALT);
        layout.strokeRect(x, y, w, h, 0.5f, PdfTheme.BORDER);
        layout.drawText(title, x + 8f, y + h - 13f, boldFont, 8.2f, PdfTheme.NAVY);

        if (module == null || module.nodes().isEmpty()) {
            String msg = module == null ? "Not available"
                    : "No dependencies (" + module.status() + ")";
            layout.drawText(msg, x + 8f, y + h / 2f, italicFont, 8f, PdfTheme.TEXT_MUTED);
            return;
        }

        // Root node at top-left of panel
        float rootX = x + 8f;
        float rootY = y + h - 40f;
        float rootW = w - 16f;
        float rootH = 18f;
        layout.fillRect(rootX, rootY, rootW, rootH, PdfTheme.NAVY);
        layout.drawText("ROOT: " + truncate(module.rootNodeId(), 38),
                rootX + 5f, rootY + 6f, boldFont, 7.2f, PdfTheme.WHITE);

        List<DependencyNodeInfo> directNodes = module.nodes().stream()
                .filter(DependencyNodeInfo::direct)
                .limit(MAX_GRAPH_DIRECT_NODES)
                .toList();
        List<DependencyNodeInfo> transitiveNodes = module.nodes().stream()
                .filter(n -> !n.direct())
                .limit(MAX_GRAPH_TRANSITIVE_NODES)
                .toList();

        float colDirectX = x + 12f;
        float colTransX = x + w * 0.52f;
        float nodeW = w * 0.43f;
        float nodeH = 17f;
        float startY = rootY - 26f;
        float stepY = 21f;

        Map<String, float[]> nodeAnchors = new LinkedHashMap<>();

        for (int i = 0; i < directNodes.size(); i++) {
            DependencyNodeInfo n = directNodes.get(i);
            float ny = startY - i * stepY;
            if (ny < y + 18f) {
                break;
            }
            Color accent = resolveNodeColor(n, primaryHighlightKeys, modifiedKeys, isBeforePanel);
            drawGraphNodeBox(layout, colDirectX, ny, nodeW, nodeH, n, accent, false);
            // Directed edge from root -> direct
            drawArrow(layout, rootX + 10f, rootY, colDirectX, ny + nodeH / 2f, PdfTheme.TEXT_MUTED);
            nodeAnchors.put(n.nodeId(), new float[]{colDirectX + nodeW, ny + nodeH / 2f});
        }

        for (int i = 0; i < transitiveNodes.size(); i++) {
            DependencyNodeInfo n = transitiveNodes.get(i);
            float ny = startY - i * stepY;
            if (ny < y + 18f) {
                break;
            }
            Color accent = resolveNodeColor(n, primaryHighlightKeys, modifiedKeys, isBeforePanel);
            drawGraphNodeBox(layout, colTransX, ny, nodeW, nodeH, n, accent, true);

            // Connect from actual parent edge if visible, else nearest direct node
            float[] parentAnchor = findParentAnchor(n, module.edges(), nodeAnchors);
            if (parentAnchor != null) {
                drawArrow(layout, parentAnchor[0], parentAnchor[1], colTransX, ny + nodeH / 2f, PdfTheme.BORDER);
            }
        }

        int shown = Math.min(directNodes.size(), MAX_GRAPH_DIRECT_NODES)
                + Math.min(transitiveNodes.size(), MAX_GRAPH_TRANSITIVE_NODES);
        if (module.nodes().size() > shown) {
            layout.drawText("Showing " + shown + " of " + module.nodes().size() + " nodes (see tables below)",
                    x + 8f, y + 5f, italicFont, 6.8f, PdfTheme.TEXT_MUTED);
        }
    }

    private float[] findParentAnchor(
            DependencyNodeInfo node,
            List<DependencyEdgeInfo> edges,
            Map<String, float[]> anchors
    ) {
        for (DependencyEdgeInfo edge : edges) {
            if (edge.outcome() == DependencyEdgeOutcome.SELECTED
                    && node.nodeId().equals(edge.childNodeId())
                    && anchors.containsKey(edge.parentNodeId())) {
                return anchors.get(edge.parentNodeId());
            }
        }
        return anchors.isEmpty() ? null : anchors.values().iterator().next();
    }

    private Color resolveNodeColor(
            DependencyNodeInfo node,
            Set<String> primaryHighlightKeys,
            Set<String> modifiedKeys,
            boolean isBeforePanel
    ) {
        String ga = node.groupId() + ":" + node.artifactId();
        if (primaryHighlightKeys.contains(ga)) {
            return isBeforePanel ? PdfTheme.RED : PdfTheme.GREEN;
        }
        if (modifiedKeys.contains(ga)) {
            return PdfTheme.AMBER;
        }
        return PdfTheme.TEXT_MUTED;
    }

    private void drawGraphNodeBox(
            PdfDocumentLayout layout,
            float x,
            float y,
            float w,
            float h,
            DependencyNodeInfo node,
            Color accent,
            boolean dashed
    ) throws IOException {
        Color bg = accent.equals(PdfTheme.GREEN) ? PdfTheme.GREEN_LIGHT
                : accent.equals(PdfTheme.RED) ? PdfTheme.RED_LIGHT
                : accent.equals(PdfTheme.AMBER) ? PdfTheme.AMBER_LIGHT
                : PdfTheme.WHITE;

        layout.fillRect(x, y, w, h, bg);
        if (dashed) {
            layout.contentStream().setLineDashPattern(new float[]{2.5f, 2f}, 0f);
        }
        layout.strokeRect(x, y, w, h, 0.9f, accent);
        if (dashed) {
            layout.contentStream().setLineDashPattern(new float[]{}, 0f);
        }

        String label = truncate(node.artifactId() + ":" + node.version(), 20);
        layout.drawText(label, x + 4f, y + 5.5f, regularFont, 6.8f, PdfTheme.TEXT_DARK);
    }

    private void drawArrow(
            PdfDocumentLayout layout,
            float x1,
            float y1,
            float x2,
            float y2,
            Color color
    ) throws IOException {
        layout.drawLine(x1, y1, x2, y2, 0.6f, color);
        // Small arrowhead at (x2, y2)
        PDPageContentStream cs = layout.contentStream();
        cs.setNonStrokingColor(color);
        cs.moveTo(x2, y2);
        cs.lineTo(x2 - 4f, y2 + 2f);
        cs.lineTo(x2 - 4f, y2 - 2f);
        cs.closePath();
        cs.fill();
    }

    private void drawLegendSwatch(PdfDocumentLayout layout, float x, float y, Color color, String label)
            throws IOException {
        layout.fillRect(x, y, 8f, 8f, color);
        layout.drawText(label, x + 11f, y + 1f, regularFont, 7.5f, PdfTheme.TEXT_DARK);
    }

    private void drawHorizontalBarChart(
            PdfDocumentLayout layout,
            String title,
            List<BarEntry> entries,
            int maxValue
    ) throws IOException {
        if (entries.isEmpty()) {
            return;
        }
        float rowH = 18f;
        float chartH = 34f + entries.size() * rowH;
        layout.ensureSpace(chartH + 8f);

        float topY = layout.cursorY();
        float bottomY = topY - chartH;
        layout.fillRect(PdfTheme.MARGIN_LEFT, bottomY, PdfTheme.CONTENT_WIDTH, chartH, PdfTheme.WHITE);
        layout.strokeRect(PdfTheme.MARGIN_LEFT, bottomY, PdfTheme.CONTENT_WIDTH, chartH, 0.7f, PdfTheme.BORDER);
        layout.drawText(title, PdfTheme.MARGIN_LEFT + 10f, topY - 15f, boldFont, 9.5f, PdfTheme.NAVY);

        float labelX = PdfTheme.MARGIN_LEFT + 10f;
        float barStartX = PdfTheme.MARGIN_LEFT + 185f;
        float maxBarWidth = PdfTheme.CONTENT_WIDTH - 235f;
        float safeMax = Math.max(1, maxValue);

        float y = topY - 34f;
        for (BarEntry entry : entries) {
            layout.drawText(truncate(entry.label(), 32), labelX, y + 4f, regularFont, 8f, PdfTheme.TEXT_DARK);
            float barW = Math.max(entry.value() > 0 ? 4f : 0f, (entry.value() / safeMax) * maxBarWidth);
            layout.fillRect(barStartX, y + 2f, maxBarWidth, 10f, PdfTheme.ROW_ALT);
            if (barW > 0f) {
                layout.fillRect(barStartX, y + 2f, barW, 10f, entry.color());
            }
            layout.drawText(String.valueOf(entry.value()), barStartX + maxBarWidth + 8f, y + 4f,
                    boldFont, 8f, PdfTheme.TEXT_DARK);
            y -= rowH;
        }

        layout.advanceY(chartH + 8f);
    }

    private void drawVerticalBarChart(PdfDocumentLayout layout, String title, List<BarEntry> entries)
            throws IOException {
        float chartH = 148f;
        layout.ensureSpace(chartH + 8f);

        float topY = layout.cursorY();
        float bottomY = topY - chartH;
        layout.fillRect(PdfTheme.MARGIN_LEFT, bottomY, PdfTheme.CONTENT_WIDTH, chartH, PdfTheme.WHITE);
        layout.strokeRect(PdfTheme.MARGIN_LEFT, bottomY, PdfTheme.CONTENT_WIDTH, chartH, 0.7f, PdfTheme.BORDER);
        layout.drawText(title, PdfTheme.MARGIN_LEFT + 10f, topY - 15f, boldFont, 9.5f, PdfTheme.NAVY);

        int maxVal = entries.stream().mapToInt(BarEntry::value).max().orElse(1);
        float safeMax = Math.max(1, maxVal);
        float baselineY = bottomY + 28f;
        float plotH = chartH - 62f;
        float slotW = (PdfTheme.CONTENT_WIDTH - 40f) / entries.size();
        float barW = Math.min(48f, slotW * 0.52f);

        layout.drawLine(PdfTheme.MARGIN_LEFT + 20f, baselineY,
                PdfTheme.MARGIN_LEFT + PdfTheme.CONTENT_WIDTH - 20f, baselineY, 0.8f, PdfTheme.BORDER);

        for (int i = 0; i < entries.size(); i++) {
            BarEntry entry = entries.get(i);
            float centerX = PdfTheme.MARGIN_LEFT + 20f + slotW * (i + 0.5f);
            float bx = centerX - barW / 2f;
            float bh = entry.value() > 0 ? Math.max(4f, (entry.value() / safeMax) * plotH) : 0f;

            if (bh > 0f) {
                layout.fillRect(bx, baselineY, barW, bh, entry.color());
            }
            String valStr = String.valueOf(entry.value());
            float valW = layout.textWidth(valStr, boldFont, 8.5f);
            layout.drawText(valStr, centerX - valW / 2f, baselineY + bh + 4f, boldFont, 8.5f, PdfTheme.TEXT_DARK);

            String lbl = truncate(entry.label(), 22);
            float lblW = layout.textWidth(lbl, regularFont, 7.5f);
            layout.drawText(lbl, centerX - lblW / 2f, baselineY - 12f, regularFont, 7.5f, PdfTheme.TEXT_DARK);
        }

        layout.advanceY(chartH + 8f);
    }

    private ModuleDependencyGraph pickPrimaryModule(ContextGraphDto graph) {
        if (graph == null || graph.moduleGraphs().isEmpty()) {
            return null;
        }
        return graph.moduleGraphs().stream()
                .max((a, b) -> Integer.compare(a.nodes().size(), b.nodes().size()))
                .orElse(graph.moduleGraphs().get(0));
    }

    private String truncate(String s, int maxLen) {
        if (s == null) {
            return "";
        }
        String clean = PdfDocumentLayout.sanitizeText(s);
        return clean.length() <= maxLen ? clean : clean.substring(0, Math.max(1, maxLen - 3)) + "...";
    }

    private record BarEntry(String label, int value, Color color) {
    }
}
