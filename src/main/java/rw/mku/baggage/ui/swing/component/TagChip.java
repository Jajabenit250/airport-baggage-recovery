package rw.mku.baggage.ui.swing.component;

import rw.mku.baggage.ui.swing.UiTheme;

import javax.swing.JComponent;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;

/**
 * A bag tag rendered as the printed article: monospace, letter-spaced, with a perforated tear
 * edge and a barcode strip.
 *
 * <p>The motif earns its place. An agent holds the passenger's claim-tag stub in one hand and
 * reads this off the screen with the other, and making the on-screen object look like the paper
 * one removes a translation step at the moment it matters most. The digits are grouped
 * {@code 0 731 402118} — leading digit, airline code, serial — which is how the number is
 * actually structured and how people read it aloud.</p>
 */
public final class TagChip extends JComponent {

    private static final int HEIGHT = 34;
    private static final int PERFORATION_WIDTH = 10;

    private String value;
    private String caption;
    private Color accent;

    public TagChip(String value, String caption, Color accent) {
        this.value = value;
        this.caption = caption;
        this.accent = accent;
        setOpaque(false);
        setFont(UiTheme.mono(14f, Font.BOLD));
    }

    public void update(String newValue, String newCaption, Color newAccent) {
        this.value = newValue;
        this.caption = newCaption;
        this.accent = newAccent;
        revalidate();
        repaint();
    }

    @Override
    public Dimension getPreferredSize() {
        FontMetrics metrics = getFontMetrics(UiTheme.mono(14f, Font.BOLD));
        int textWidth = metrics.stringWidth(value == null ? "" : value);
        return new Dimension(PERFORATION_WIDTH + 16 + textWidth + 18, HEIGHT);
    }

    @Override
    public Dimension getMaximumSize() {
        return getPreferredSize();
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            UiTheme.smooth(g);
            int width = getWidth();
            int height = Math.min(getHeight(), HEIGHT);
            int top = (getHeight() - height) / 2;

            g.setColor(UiTheme.RAISED);
            g.fillRect(0, top, width, height);
            g.setColor(UiTheme.HAIRLINE);
            g.drawRect(0, top, width - 1, height - 1);

            // Tear-off perforation: a dashed rule where the stub would separate.
            g.setColor(UiTheme.wash(accent, 0.5f));
            g.setStroke(new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER,
                    1f, new float[] { 3f, 3f }, 0f));
            g.drawLine(PERFORATION_WIDTH, top + 4, PERFORATION_WIDTH, top + height - 4);

            // Barcode strip in the margin, four bars of varying weight.
            g.setStroke(new BasicStroke(1f));
            int barX = 3;
            int[] weights = { 2, 1, 2, 1 };
            for (int weight : weights) {
                g.setColor(UiTheme.wash(accent, 0.8f));
                g.fillRect(barX, top + 7, weight, height - 14);
                barX += weight + 1;
            }

            g.setFont(UiTheme.mono(14f, Font.BOLD));
            FontMetrics metrics = g.getFontMetrics();
            g.setColor(UiTheme.INK);
            int baseline = top + (height + metrics.getAscent() - metrics.getDescent()) / 2;
            g.drawString(value == null ? "" : value, PERFORATION_WIDTH + 12, baseline);

            if (caption != null && !caption.isBlank()) {
                g.setFont(UiTheme.sans(9f, Font.BOLD));
                g.setColor(UiTheme.FAINT);
                g.drawString(caption.toUpperCase(java.util.Locale.ROOT),
                        PERFORATION_WIDTH + 12, top + 10);
            }
        } finally {
            g.dispose();
        }
    }
}
