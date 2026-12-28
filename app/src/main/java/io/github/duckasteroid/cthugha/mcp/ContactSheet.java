package io.github.duckasteroid.cthugha.mcp;

import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.List;

/**
 * Lays labelled images out as one picture for an agent: a grid of thumbnails, each with its label
 * in a band beneath it, or a stack of palette strips, each with its label to the left.
 */
final class ContactSheet {

    /** One labelled image on a sheet. */
    record Cell(String label, BufferedImage image) {}

    static final Color BACKGROUND = new Color(0x20, 0x20, 0x20);
    private static final Color LABEL = new Color(0xE0, 0xE0, 0xE0);
    private static final Font FONT = new Font(Font.SANS_SERIF, Font.PLAIN, 12);
    static final int LABEL_HEIGHT = 18;
    private static final int GAP = 4;

    private ContactSheet() {}

    /**
     * A grid of {@code columns} columns; each image is fitted (aspect kept, never enlarged) and
     * centred in a {@code cellW}×{@code cellH} box, with its label beneath.
     */
    static BufferedImage grid(List<Cell> cells, int columns, int cellW, int cellH) {
        int cols = Math.max(1, Math.min(columns, cells.size()));
        int rows = Math.max(1, (cells.size() + cols - 1) / cols);
        int w = GAP + cols * (cellW + GAP);
        int h = GAP + rows * (cellH + LABEL_HEIGHT + GAP);
        BufferedImage sheet = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = begin(sheet);
        try {
            for (int i = 0; i < cells.size(); i++) {
                int x = GAP + (i % cols) * (cellW + GAP);
                int y = GAP + (i / cols) * (cellH + LABEL_HEIGHT + GAP);
                BufferedImage img = cells.get(i).image();
                if (img != null) {
                    double f = Math.min(1.0, Math.min((double) cellW / img.getWidth(), (double) cellH / img.getHeight()));
                    int iw = Math.max(1, (int) Math.round(img.getWidth() * f));
                    int ih = Math.max(1, (int) Math.round(img.getHeight() * f));
                    g.drawImage(img, x + (cellW - iw) / 2, y + (cellH - ih) / 2, iw, ih, null);
                }
                label(g, cells.get(i).label(), x, y + cellH, cellW);
            }
        } finally {
            g.dispose();
        }
        return sheet;
    }

    /**
     * A stack of strips, one per cell: its label in a {@code labelW}-wide column on the left, its
     * image stretched to {@code stripW}×{@code stripH} on the right (palette strips, whose
     * entries are one pixel wide, are scaled without smoothing).
     */
    static BufferedImage strips(List<Cell> cells, int labelW, int stripW, int stripH) {
        int rowH = Math.max(stripH, LABEL_HEIGHT);
        int w = GAP + labelW + GAP + stripW + GAP;
        int h = GAP + Math.max(1, cells.size()) * (rowH + GAP);
        BufferedImage sheet = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = begin(sheet);
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            for (int i = 0; i < cells.size(); i++) {
                int y = GAP + i * (rowH + GAP);
                label(g, cells.get(i).label(), GAP, y + (rowH - LABEL_HEIGHT) / 2, labelW);
                BufferedImage img = cells.get(i).image();
                if (img != null) g.drawImage(img, GAP + labelW + GAP, y + (rowH - stripH) / 2, stripW, stripH, null);
            }
        } finally {
            g.dispose();
        }
        return sheet;
    }

    private static Graphics2D begin(BufferedImage sheet) {
        Graphics2D g = sheet.createGraphics();
        g.setColor(BACKGROUND);
        g.fillRect(0, 0, sheet.getWidth(), sheet.getHeight());
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setFont(FONT);
        return g;
    }

    /** Draws {@code text} in a {@code width}×{@link #LABEL_HEIGHT} band, cut short with "…" if it doesn't fit. */
    private static void label(Graphics2D g, String text, int x, int y, int width) {
        FontMetrics fm = g.getFontMetrics();
        String s = fit(text == null ? "" : text, width - 4, fm::stringWidth);
        g.setColor(LABEL);
        g.drawString(s, x + 2, y + (LABEL_HEIGHT + fm.getAscent() - fm.getDescent()) / 2);
    }

    /** {@code text}, or its longest prefix plus "…" that is at most {@code width} wide. */
    static String fit(String text, int width, java.util.function.ToIntFunction<String> measure) {
        if (measure.applyAsInt(text) <= width) return text;
        for (int n = text.length() - 1; n > 0; n--) {
            String s = text.substring(0, n).stripTrailing() + "…";
            if (measure.applyAsInt(s) <= width) return s;
        }
        return "…";
    }
}
