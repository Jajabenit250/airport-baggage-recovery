package rw.mku.baggage.ui.swing.component;

import rw.mku.baggage.ui.swing.UiTheme;

import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;

/**
 * The status pill: the one fully-rounded shape in an interface built from sharp rectangles.
 *
 * <p>That inconsistency is deliberate. Everything else on screen is a panel, a row or a field;
 * the pill is a <em>value</em>, and giving it a silhouette nothing else has means the eye finds
 * every status on a dense screen without reading. A filled dot at low opacity plus a solid ring
 * keeps it legible against both the panel and the selected-row surfaces.</p>
 *
 * <p>Painted rather than composed from Swing components, because these are drawn dozens of times
 * per table repaint and a nested {@code JPanel} per cell would be visible in the scroll.</p>
 */
public final class Pill {

    private static final int PADDING_X = 9;
    private static final int PADDING_Y = 4;
    private static final int DOT = 6;

    private Pill() {
    }

    /**
     * Paints a pill and returns the width consumed.
     *
     * @param g      target graphics, already translated to the cell origin
     * @param text   label, rendered in small bold caps
     * @param colour the semantic hue for this value
     * @param x      left edge
     * @param y      vertical centre
     */
    public static int paint(Graphics2D g, String text, Color colour, int x, int y) {
        UiTheme.smooth(g);
        Font font = UiTheme.sans(10.5f, Font.BOLD);
        g.setFont(font);
        FontMetrics metrics = g.getFontMetrics();

        String label = text.toUpperCase(java.util.Locale.ROOT);
        int textWidth = metrics.stringWidth(label);
        int width = PADDING_X * 2 + DOT + 6 + textWidth;
        int height = metrics.getHeight() + PADDING_Y * 2 - 4;
        int top = y - height / 2;

        g.setColor(UiTheme.wash(colour, 0.14f));
        g.fillRoundRect(x, top, width, height, height, height);
        g.setColor(UiTheme.wash(colour, 0.45f));
        g.drawRoundRect(x, top, width - 1, height - 1, height, height);

        int dotY = y - DOT / 2;
        g.setColor(colour);
        g.fillOval(x + PADDING_X, dotY, DOT, DOT);

        g.setColor(colour.brighter());
        g.drawString(label, x + PADDING_X + DOT + 6,
                y + (metrics.getAscent() - metrics.getDescent()) / 2);
        return width;
    }

    /** Width a pill will occupy, for column sizing. */
    public static int width(Graphics2D g, String text) {
        g.setFont(UiTheme.sans(10.5f, Font.BOLD));
        return PADDING_X * 2 + DOT + 6
                + g.getFontMetrics().stringWidth(text.toUpperCase(java.util.Locale.ROOT));
    }

    /**
     * Paints the three-pixel status spine down the left edge of a row.
     *
     * <p>This is what makes a long case list scannable: the operator reads colour down the left
     * gutter and only stops to read text where the colour is wrong for what they expect.</p>
     */
    public static void paintSpine(Graphics2D g, Color colour, int height) {
        g.setColor(colour);
        g.fillRect(0, 0, 3, height);
    }

    /** A standalone pill, for use outside a table cell. */
    public static final class Label extends javax.swing.JComponent {

        private String text;
        private Color colour;

        public Label(String text, Color colour) {
            this.text = text;
            this.colour = colour;
            setOpaque(false);
        }

        public void update(String newText, Color newColour) {
            this.text = newText;
            this.colour = newColour;
            revalidate();
            repaint();
        }

        @Override
        public java.awt.Dimension getPreferredSize() {
            java.awt.FontMetrics metrics = getFontMetrics(UiTheme.sans(10.5f, Font.BOLD));
            return new java.awt.Dimension(
                    PADDING_X * 2 + DOT + 6
                            + metrics.stringWidth(text.toUpperCase(java.util.Locale.ROOT)),
                    metrics.getHeight() + PADDING_Y * 2);
        }

        @Override
        public java.awt.Dimension getMaximumSize() {
            return getPreferredSize();
        }

        @Override
        protected void paintComponent(java.awt.Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                Pill.paint(g, text, colour, 0, getHeight() / 2);
            } finally {
                g.dispose();
            }
        }
    }
}
