package com.upgradeguard.analysis.pdf;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;

import java.awt.Color;
import java.io.Closeable;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Stateful multi-page A4 layout helper over Apache PDFBox 3.x.
 * Handles automatic page breaks, wrapped text, alternating-row tables with
 * repeated headers, callout boxes, KPI cards, and running headers/footers.
 */
final class PdfDocumentLayout implements Closeable {

    private final PDDocument document;
    private final String headerTitle;
    private final String analysisId;
    private final PDType1Font regularFont = PdfTheme.fontRegular();
    private final PDType1Font boldFont = PdfTheme.fontBold();
    private final PDType1Font italicFont = PdfTheme.fontItalic();
    private final PDType1Font monoFont = PdfTheme.fontMono();

    private PDPage currentPage;
    private PDPageContentStream cs;
    private float cursorY;

    PdfDocumentLayout(PDDocument document, String headerTitle, String analysisId) throws IOException {
        this.document = document;
        this.headerTitle = sanitizeText(headerTitle);
        this.analysisId = sanitizeText(analysisId);
        newPage();
    }

    PDPageContentStream contentStream() {
        return cs;
    }

    float cursorY() {
        return cursorY;
    }

    void advanceY(float delta) {
        cursorY -= delta;
    }

    void newPage() throws IOException {
        if (cs != null) {
            cs.close();
        }
        currentPage = new PDPage(PdfTheme.PAGE_SIZE);
        document.addPage(currentPage);
        cs = new PDPageContentStream(document, currentPage);
        cursorY = PdfTheme.PAGE_HEIGHT - PdfTheme.MARGIN_TOP;
    }

    void ensureSpace(float requiredHeight) throws IOException {
        if (cursorY - requiredHeight < PdfTheme.MARGIN_BOTTOM) {
            newPage();
        }
    }

    void drawCoverBanner(String productTitle, String subtitle, String statusLabel, Color statusColor)
            throws IOException {
        float bannerHeight = 76f;
        float topY = cursorY;
        float bottomY = topY - bannerHeight;

        fillRect(PdfTheme.MARGIN_LEFT, bottomY, PdfTheme.CONTENT_WIDTH, bannerHeight, PdfTheme.NAVY);

        drawText(productTitle, PdfTheme.MARGIN_LEFT + 16f, topY - 26f, boldFont, 18f, PdfTheme.WHITE);
        drawText(subtitle, PdfTheme.MARGIN_LEFT + 16f, topY - 46f, regularFont, 11f, new Color(203, 213, 225));

        if (statusLabel != null && !statusLabel.isBlank()) {
            String safeStatus = sanitizeText(statusLabel);
            float badgeWidth = Math.max(96f, textWidth(safeStatus, boldFont, 9f) + 20f);
            float badgeX = PdfTheme.MARGIN_LEFT + PdfTheme.CONTENT_WIDTH - badgeWidth - 14f;
            float badgeY = topY - 44f;
            fillRect(badgeX, badgeY, badgeWidth, 20f, statusColor);
            float textX = badgeX + (badgeWidth - textWidth(safeStatus, boldFont, 9f)) / 2f;
            drawText(safeStatus, textX, badgeY + 6f, boldFont, 9f, PdfTheme.WHITE);
        }

        cursorY = bottomY - 14f;
    }

    void drawSectionHeading(String title) throws IOException {
        ensureSpace(46f);
        cursorY -= 6f;
        String safeTitle = sanitizeText(title);

        fillRect(PdfTheme.MARGIN_LEFT, cursorY - 18f, 4f, 18f, PdfTheme.BLUE);
        drawText(safeTitle, PdfTheme.MARGIN_LEFT + 10f, cursorY - 14f, boldFont, 13f, PdfTheme.NAVY);

        cursorY -= 23f;
        drawLine(PdfTheme.MARGIN_LEFT, cursorY, PdfTheme.MARGIN_LEFT + PdfTheme.CONTENT_WIDTH, cursorY,
                0.75f, PdfTheme.BORDER);
        cursorY -= 10f;
    }

    void drawSubHeading(String title) throws IOException {
        ensureSpace(26f);
        cursorY -= 2f;
        drawText(sanitizeText(title), PdfTheme.MARGIN_LEFT, cursorY - 11f, boldFont, 10.5f, PdfTheme.NAVY);
        cursorY -= 18f;
    }

    void drawParagraph(String text) throws IOException {
        drawParagraph(text, 9.5f, PdfTheme.TEXT_DARK, regularFont);
    }

    void drawMutedNote(String text) throws IOException {
        drawParagraph(text, 8.5f, PdfTheme.TEXT_MUTED, italicFont);
    }

    void drawParagraph(String text, float fontSize, Color color, PDType1Font font) throws IOException {
        List<String> lines = wrapText(sanitizeText(text), font, fontSize, PdfTheme.CONTENT_WIDTH);
        float lineHeight = fontSize + 4f;
        for (String line : lines) {
            ensureSpace(lineHeight + 2f);
            drawText(line, PdfTheme.MARGIN_LEFT, cursorY - fontSize, font, fontSize, color);
            cursorY -= lineHeight;
        }
        cursorY -= 4f;
    }

    void drawBulletList(List<String> items, Color bulletColor) throws IOException {
        if (items == null || items.isEmpty()) {
            drawMutedNote("Not available");
            return;
        }
        float fontSize = 9f;
        float lineHeight = 13f;
        float indent = 12f;
        for (String item : items) {
            List<String> lines = wrapText(sanitizeText(item), regularFont, fontSize, PdfTheme.CONTENT_WIDTH - indent);
            ensureSpace(lines.size() * lineHeight + 2f);
            for (int i = 0; i < lines.size(); i++) {
                if (i == 0) {
                    drawText("-", PdfTheme.MARGIN_LEFT + 2f, cursorY - fontSize, boldFont, fontSize, bulletColor);
                }
                drawText(lines.get(i), PdfTheme.MARGIN_LEFT + indent, cursorY - fontSize,
                        regularFont, fontSize, PdfTheme.TEXT_DARK);
                cursorY -= lineHeight;
            }
            cursorY -= 2f;
        }
        cursorY -= 3f;
    }

    void drawCalloutBox(String title, String body, Color accentColor, Color bgColor) throws IOException {
        float fontSize = 9f;
        float padding = 10f;
        List<String> bodyLines = wrapText(sanitizeText(body), regularFont, fontSize,
                PdfTheme.CONTENT_WIDTH - padding * 2 - 4f);
        float boxHeight = padding * 2 + 14f + (bodyLines.size() * 12.5f);
        ensureSpace(boxHeight + 6f);

        float bottomY = cursorY - boxHeight;
        fillRect(PdfTheme.MARGIN_LEFT, bottomY, PdfTheme.CONTENT_WIDTH, boxHeight, bgColor);
        fillRect(PdfTheme.MARGIN_LEFT, bottomY, 3.5f, boxHeight, accentColor);

        float textY = cursorY - padding - 9f;
        drawText(sanitizeText(title), PdfTheme.MARGIN_LEFT + padding + 4f, textY, boldFont, 9.5f, accentColor);
        textY -= 14f;
        for (String line : bodyLines) {
            drawText(line, PdfTheme.MARGIN_LEFT + padding + 4f, textY, regularFont, fontSize, PdfTheme.TEXT_DARK);
            textY -= 12.5f;
        }

        cursorY = bottomY - 8f;
    }

    void drawKpiRow(List<KpiCard> cards) throws IOException {
        if (cards == null || cards.isEmpty()) {
            return;
        }
        float cardHeight = 48f;
        ensureSpace(cardHeight + 8f);
        float gap = 8f;
        float cardWidth = (PdfTheme.CONTENT_WIDTH - gap * (cards.size() - 1)) / cards.size();
        float bottomY = cursorY - cardHeight;

        for (int i = 0; i < cards.size(); i++) {
            KpiCard card = cards.get(i);
            float x = PdfTheme.MARGIN_LEFT + i * (cardWidth + gap);
            fillRect(x, bottomY, cardWidth, cardHeight, card.bgColor());
            strokeRect(x, bottomY, cardWidth, cardHeight, 0.7f, PdfTheme.BORDER);
            fillRect(x, bottomY + cardHeight - 3f, cardWidth, 3f, card.accentColor());

            String val = sanitizeText(card.value());
            String lbl = sanitizeText(card.label());
            drawText(val, x + 8f, bottomY + 22f, boldFont, 14f, card.accentColor());
            List<String> lblLines = wrapText(lbl, regularFont, 7.5f, cardWidth - 14f);
            if (!lblLines.isEmpty()) {
                drawText(lblLines.get(0), x + 8f, bottomY + 9f, regularFont, 7.5f, PdfTheme.TEXT_MUTED);
            }
        }
        cursorY = bottomY - 10f;
    }

    void drawKeyValueTable(List<String[]> pairs) throws IOException {
        if (pairs == null || pairs.isEmpty()) {
            return;
        }
        drawTable(
                List.of("Attribute", "Value"),
                pairs.stream().map(p -> List.of(p[0], p[1] == null || p[1].isBlank() ? "Not available" : p[1])).toList(),
                new float[]{0.30f, 0.70f}
        );
    }

    void drawTable(List<String> headers, List<List<String>> rows, float[] columnFractions) throws IOException {
        float fontSize = 8.2f;
        float headerFontSize = 8.5f;
        float cellPaddingX = 5f;
        float cellPaddingY = 4f;
        float lineHeight = 11f;
        float headerHeight = 20f;

        float[] widths = new float[columnFractions.length];
        for (int i = 0; i < columnFractions.length; i++) {
            widths[i] = PdfTheme.CONTENT_WIDTH * columnFractions[i];
        }

        ensureSpace(headerHeight + 22f);
        drawTableHeader(headers, widths, headerHeight, headerFontSize, cellPaddingX);

        if (rows == null || rows.isEmpty()) {
            ensureSpace(20f);
            float bottomY = cursorY - 20f;
            fillRect(PdfTheme.MARGIN_LEFT, bottomY, PdfTheme.CONTENT_WIDTH, 20f, PdfTheme.ROW_ALT);
            strokeRect(PdfTheme.MARGIN_LEFT, bottomY, PdfTheme.CONTENT_WIDTH, 20f, 0.5f, PdfTheme.BORDER);
            drawText("No entries recorded.", PdfTheme.MARGIN_LEFT + cellPaddingX, bottomY + 6f,
                    italicFont, fontSize, PdfTheme.TEXT_MUTED);
            cursorY = bottomY - 8f;
            return;
        }

        for (int r = 0; r < rows.size(); r++) {
            List<String> row = rows.get(r);
            List<List<String>> wrappedCells = new ArrayList<>(widths.length);
            int maxLines = 1;
            for (int c = 0; c < widths.length; c++) {
                String rawCell = c < row.size() && row.get(c) != null ? row.get(c) : "-";
                List<String> lines = wrapText(sanitizeText(rawCell), regularFont, fontSize,
                        Math.max(18f, widths[c] - cellPaddingX * 2));
                if (lines.isEmpty()) {
                    lines = List.of("-");
                }
                wrappedCells.add(lines);
                maxLines = Math.max(maxLines, lines.size());
            }

            float rowHeight = cellPaddingY * 2 + maxLines * lineHeight;
            if (cursorY - rowHeight < PdfTheme.MARGIN_BOTTOM) {
                newPage();
                drawTableHeader(headers, widths, headerHeight, headerFontSize, cellPaddingX);
            }

            float bottomY = cursorY - rowHeight;
            Color rowBg = (r % 2 == 1) ? PdfTheme.ROW_ALT : PdfTheme.WHITE;
            fillRect(PdfTheme.MARGIN_LEFT, bottomY, PdfTheme.CONTENT_WIDTH, rowHeight, rowBg);
            strokeRect(PdfTheme.MARGIN_LEFT, bottomY, PdfTheme.CONTENT_WIDTH, rowHeight, 0.4f, PdfTheme.BORDER);

            float x = PdfTheme.MARGIN_LEFT;
            for (int c = 0; c < widths.length; c++) {
                if (c > 0) {
                    drawLine(x, bottomY, x, cursorY, 0.35f, PdfTheme.BORDER);
                }
                List<String> lines = wrappedCells.get(c);
                float textY = cursorY - cellPaddingY - fontSize;
                for (String line : lines) {
                    drawText(line, x + cellPaddingX, textY, regularFont, fontSize, PdfTheme.TEXT_DARK);
                    textY -= lineHeight;
                }
                x += widths[c];
            }

            cursorY = bottomY;
        }
        cursorY -= 8f;
    }

    private void drawTableHeader(
            List<String> headers,
            float[] widths,
            float headerHeight,
            float fontSize,
            float paddingX
    ) throws IOException {
        float bottomY = cursorY - headerHeight;
        fillRect(PdfTheme.MARGIN_LEFT, bottomY, PdfTheme.CONTENT_WIDTH, headerHeight, PdfTheme.NAVY);
        float x = PdfTheme.MARGIN_LEFT;
        for (int c = 0; c < widths.length; c++) {
            String h = c < headers.size() ? sanitizeText(headers.get(c)) : "";
            List<String> wrapped = wrapText(h, boldFont, fontSize, Math.max(18f, widths[c] - paddingX * 2));
            String label = wrapped.isEmpty() ? "" : wrapped.get(0);
            drawText(label, x + paddingX, bottomY + 6f, boldFont, fontSize, PdfTheme.WHITE);
            x += widths[c];
        }
        cursorY = bottomY;
    }

    void stampHeadersAndFooters() throws IOException {
        if (cs != null) {
            cs.close();
            cs = null;
        }
        int totalPages = document.getNumberOfPages();
        for (int i = 0; i < totalPages; i++) {
            PDPage page = document.getPage(i);
            try (PDPageContentStream stamp = new PDPageContentStream(
                    document, page, PDPageContentStream.AppendMode.APPEND, true, true)) {
                // Header
                float headerY = PdfTheme.PAGE_HEIGHT - 28f;
                stamp.setNonStrokingColor(PdfTheme.TEXT_MUTED);
                stamp.beginText();
                stamp.setFont(boldFont, 8f);
                stamp.newLineAtOffset(PdfTheme.MARGIN_LEFT, headerY);
                stamp.showText(headerTitle);
                stamp.endText();

                String rightHeader = "Analysis ID: " + analysisId;
                float rhWidth = textWidth(rightHeader, regularFont, 8f);
                stamp.beginText();
                stamp.setFont(regularFont, 8f);
                stamp.newLineAtOffset(PdfTheme.PAGE_WIDTH - PdfTheme.MARGIN_RIGHT - rhWidth, headerY);
                stamp.showText(rightHeader);
                stamp.endText();

                stamp.setStrokingColor(PdfTheme.BORDER);
                stamp.setLineWidth(0.5f);
                stamp.moveTo(PdfTheme.MARGIN_LEFT, headerY - 5f);
                stamp.lineTo(PdfTheme.PAGE_WIDTH - PdfTheme.MARGIN_RIGHT, headerY - 5f);
                stamp.stroke();

                // Footer
                float footerY = 24f;
                stamp.moveTo(PdfTheme.MARGIN_LEFT, footerY + 11f);
                stamp.lineTo(PdfTheme.PAGE_WIDTH - PdfTheme.MARGIN_RIGHT, footerY + 11f);
                stamp.stroke();

                stamp.setNonStrokingColor(PdfTheme.TEXT_MUTED);
                stamp.beginText();
                stamp.setFont(regularFont, 8f);
                stamp.newLineAtOffset(PdfTheme.MARGIN_LEFT, footerY);
                stamp.showText("UpgradeGuard Prototype - Profile-Aware Dependency Upgrade Risk Analysis");
                stamp.endText();

                String pageText = "Page " + (i + 1) + " of " + totalPages;
                float ptWidth = textWidth(pageText, boldFont, 8f);
                stamp.beginText();
                stamp.setFont(boldFont, 8f);
                stamp.newLineAtOffset(PdfTheme.PAGE_WIDTH - PdfTheme.MARGIN_RIGHT - ptWidth, footerY);
                stamp.showText(pageText);
                stamp.endText();
            }
        }
    }

    void fillRect(float x, float y, float w, float h, Color color) throws IOException {
        cs.setNonStrokingColor(color);
        cs.addRect(x, y, w, h);
        cs.fill();
    }

    void strokeRect(float x, float y, float w, float h, float width, Color color) throws IOException {
        cs.setStrokingColor(color);
        cs.setLineWidth(width);
        cs.addRect(x, y, w, h);
        cs.stroke();
    }

    void drawLine(float x1, float y1, float x2, float y2, float width, Color color) throws IOException {
        cs.setStrokingColor(color);
        cs.setLineWidth(width);
        cs.moveTo(x1, y1);
        cs.lineTo(x2, y2);
        cs.stroke();
    }

    void drawText(String text, float x, float y, PDType1Font font, float size, Color color) throws IOException {
        cs.setNonStrokingColor(color);
        cs.beginText();
        cs.setFont(font, size);
        cs.newLineAtOffset(x, y);
        cs.showText(sanitizeText(text));
        cs.endText();
    }

    float textWidth(String text, PDType1Font font, float size) throws IOException {
        return (font.getStringWidth(sanitizeText(text)) / 1000f) * size;
    }

    List<String> wrapText(String text, PDType1Font font, float fontSize, float maxWidth) throws IOException {
        String safe = sanitizeText(text);
        if (safe.isEmpty()) {
            return List.of("");
        }
        List<String> lines = new ArrayList<>();
        for (String paragraph : safe.split("\n", -1)) {
            if (paragraph.isEmpty()) {
                lines.add("");
                continue;
            }
            String[] words = paragraph.split(" ");
            StringBuilder current = new StringBuilder();
            for (String word : words) {
                if (word.isEmpty()) {
                    continue;
                }
                String candidate = current.isEmpty() ? word : current + " " + word;
                if (textWidth(candidate, font, fontSize) <= maxWidth) {
                    current = new StringBuilder(candidate);
                } else {
                    if (!current.isEmpty()) {
                        lines.add(current.toString());
                        current = new StringBuilder();
                    }
                    // Break oversized single tokens (e.g. long SHA-256 hashes or URLs)
                    if (textWidth(word, font, fontSize) > maxWidth) {
                        StringBuilder chunk = new StringBuilder();
                        for (int i = 0; i < word.length(); i++) {
                            char ch = word.charAt(i);
                            if (textWidth(chunk.toString() + ch, font, fontSize) > maxWidth && !chunk.isEmpty()) {
                                lines.add(chunk.toString());
                                chunk = new StringBuilder();
                            }
                            chunk.append(ch);
                        }
                        current = chunk;
                    } else {
                        current.append(word);
                    }
                }
            }
            if (!current.isEmpty()) {
                lines.add(current.toString());
            }
        }
        return lines;
    }

    static String sanitizeText(String raw) {
        if (raw == null) {
            return "";
        }
        String redacted = raw
                .replaceAll("(https?://)[^/@\\s]+@", "$1***@")
                .replaceAll("(?i)(ghp_|github_pat_|Bearer\\s+)[A-Za-z0-9_.-]+", "$1***");
        String normalized = redacted
                .replace('\r', ' ')
                .replace('\t', ' ')
                .replace("→", "->")
                .replace("—", "-")
                .replace("–", "-")
                .replace("×", "x")
                .replace("•", "-")
                .replace("“", "\"")
                .replace("”", "\"")
                .replace("’", "'");
        StringBuilder sb = new StringBuilder(normalized.length());
        for (int i = 0; i < normalized.length(); i++) {
            char c = normalized.charAt(i);
            if (c == '\n' || (c >= 32 && c <= 126) || (c >= 160 && c <= 255)) {
                sb.append(c);
            } else {
                sb.append(' ');
            }
        }
        return sb.toString();
    }

    @Override
    public void close() throws IOException {
        if (cs != null) {
            cs.close();
            cs = null;
        }
    }

    record KpiCard(String label, String value, Color accentColor, Color bgColor) {
    }
}
