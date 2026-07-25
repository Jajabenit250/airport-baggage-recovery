package rw.mku.baggage.ui.swing.component;

import rw.mku.baggage.ui.swing.UiTheme;

import javax.swing.JComponent;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.util.ArrayList;
import java.util.List;

/**
 * Horizontal bars for the ageing distribution.
 *
 * <p>Horizontal, not vertical: the band labels are text ("24-48h") and horizontal bars let them
 * sit on a readable baseline instead of being rotated or truncated under a column. The bars run
 * cool to hot left to right, so the shape of the distribution carries the message — a healthy day
 * is a tall stack on the left, a bad one leans right — before a single number is read.</p>
 *
 * <p>Empty data draws an explicit "no open cases" line rather than an empty frame, because a
 * blank chart is indistinguishable from a broken one.</p>
 */
public final class BandChart extends JComponent {

    /**
     * One bar.
     *
     * @param label band name
     * @param count value
     * @param hot   0.0 for the coolest band, 1.0 for the hottest, driving the colour ramp
     */
    public record Band(String label, long count, double hot) {
    }

    private static final int BAR_HEIGHT = 20;
    private static final int GAP = 12;
    private static final int LABEL_WIDTH = 66;
    private static final int VALUE_WIDTH = 46;

    private final List<Band> bands = new ArrayList<>();
    private String emptyMessage = "No open cases in this window.";

    public BandChart() {
        setOpaque(false);
    }

    public void setBands(List<Band> values) {
        bands.clear();
        bands.addAll(values);
        revalidate();
        repaint();
    }

    public void setEmptyMessage(String message) {
        this.emptyMessage = message;
        repaint();
    }

    @Override
    public Dimension getPreferredSize() {
        int rows = Math.max(1, bands.size());
        return new Dimension(360, rows * (BAR_HEIGHT + GAP) + 8);
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            UiTheme.smooth(g);
            long max = bands.stream().mapToLong(Band::count).max().orElse(0);

            if (bands.isEmpty() || max == 0) {
                g.setFont(UiTheme.sans(12.5f, Font.PLAIN));
                g.setColor(UiTheme.FAINT);
                g.drawString(emptyMessage, 4, 24);
                return;
            }

            int trackWidth = Math.max(60, getWidth() - LABEL_WIDTH - VALUE_WIDTH - 8);
            int y = 6;

            for (Band band : bands) {
                Color colour = rampColour(band.hot());
                FontMetrics metrics;

                g.setFont(UiTheme.mono(11.5f, Font.PLAIN));
                metrics = g.getFontMetrics();
                g.setColor(UiTheme.MUTED);
                g.drawString(band.label(), 0,
                        y + (BAR_HEIGHT + metrics.getAscent() - metrics.getDescent()) / 2);

                // Track, then fill: the empty remainder shows the scale of what is missing.
                g.setColor(new Color(0x1A1F28));
                g.fillRect(LABEL_WIDTH, y, trackWidth, BAR_HEIGHT);

                int filled = (int) Math.round(trackWidth * (band.count() / (double) max));
                if (filled > 0) {
                    g.setColor(UiTheme.wash(colour, 0.85f));
                    g.fillRect(LABEL_WIDTH, y, Math.max(2, filled), BAR_HEIGHT);
                    g.setColor(colour);
                    g.fillRect(LABEL_WIDTH, y, 2, BAR_HEIGHT);
                }

                g.setFont(UiTheme.mono(12.5f, Font.BOLD));
                metrics = g.getFontMetrics();
                g.setColor(band.count() == 0 ? UiTheme.FAINT : UiTheme.INK);
                g.drawString(String.valueOf(band.count()), LABEL_WIDTH + trackWidth + 10,
                        y + (BAR_HEIGHT + metrics.getAscent() - metrics.getDescent()) / 2);

                y += BAR_HEIGHT + GAP;
            }
        } finally {
            g.dispose();
        }
    }

    /** Cool cyan through amber to red as bands age. */
    private static Color rampColour(double hot) {
        double t = Math.clamp(hot, 0.0, 1.0);
        if (t < 0.5) {
            return blend(UiTheme.ACCENT, UiTheme.AMBER, t * 2);
        }
        return blend(UiTheme.AMBER, UiTheme.RED, (t - 0.5) * 2);
    }

    private static Color blend(Color from, Color to, double t) {
        return new Color(
                (int) Math.round(from.getRed() + (to.getRed() - from.getRed()) * t),
                (int) Math.round(from.getGreen() + (to.getGreen() - from.getGreen()) * t),
                (int) Math.round(from.getBlue() + (to.getBlue() - from.getBlue()) * t));
    }
}
