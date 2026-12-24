package com.upgradeguard.analysis.pdf;

import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;

import java.awt.Color;

/**
 * Typography, page geometry, and restrained technical-report colour palette
 * used across UpgradeGuard PDF exports.
 */
final class PdfTheme {

    private PdfTheme() {
    }

    static final PDRectangle PAGE_SIZE = PDRectangle.A4;
    static final float PAGE_WIDTH = PAGE_SIZE.getWidth();
    static final float PAGE_HEIGHT = PAGE_SIZE.getHeight();

    static final float MARGIN_LEFT = 44f;
    static final float MARGIN_RIGHT = 44f;
    static final float MARGIN_TOP = 54f;
    static final float MARGIN_BOTTOM = 46f;
    static final float CONTENT_WIDTH = PAGE_WIDTH - MARGIN_LEFT - MARGIN_RIGHT;

    // Restrained technical-report palette
    static final Color NAVY = new Color(27, 42, 74);
    static final Color NAVY_LIGHT = new Color(238, 242, 249);
    static final Color BLUE = new Color(37, 99, 235);
    static final Color BLUE_LIGHT = new Color(239, 246, 255);
    static final Color GREEN = new Color(21, 128, 61);
    static final Color GREEN_LIGHT = new Color(236, 253, 245);
    static final Color RED = new Color(185, 28, 28);
    static final Color RED_LIGHT = new Color(254, 242, 242);
    static final Color AMBER = new Color(180, 83, 9);
    static final Color AMBER_LIGHT = new Color(255, 251, 235);
    static final Color TEXT_DARK = new Color(31, 41, 55);
    static final Color TEXT_MUTED = new Color(107, 114, 128);
    static final Color BORDER = new Color(209, 213, 219);
    static final Color ROW_ALT = new Color(248, 250, 252);
    static final Color WHITE = Color.WHITE;

    static PDType1Font fontRegular() {
        return new PDType1Font(Standard14Fonts.FontName.HELVETICA);
    }

    static PDType1Font fontBold() {
        return new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
    }

    static PDType1Font fontItalic() {
        return new PDType1Font(Standard14Fonts.FontName.HELVETICA_OBLIQUE);
    }

    static PDType1Font fontMono() {
        return new PDType1Font(Standard14Fonts.FontName.COURIER);
    }
}
