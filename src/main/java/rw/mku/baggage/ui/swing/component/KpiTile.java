package rw.mku.baggage.ui.swing.component;

import rw.mku.baggage.ui.swing.UiTheme;

import javax.swing.JComponent;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;

/**
 * A single headline figure: large tabular numeral, small caps caption, optional footnote.
 *
 * <p>The number is the hero and everything else is set at a whisper — caption above in 10px
 * letter-spaced caps, footnote below in muted grey. A supervisor glancing at the reports screen
 * should register six figures in about a second, which only works if nothing competes with the
 * digits. Monospace keeps the numerals tabular, so a column of tiles has its digits aligned
 * rather than dancing as values change.</p>
 */
public final class KpiTile extends JComponent {

    private final String caption;
    private String value;
    private String footnote;
    private Color accent;

    public KpiTile(String caption, String value, String footnote, Color accent) {
        this.caption = caption;
        this.value = value;
        this.footnote = footnote;
        this.accent = accent;
        setOpaque(false);
        setPreferredSize(new Dimension(190, 104));
        setMinimumSize(new Dimension(150, 104));
    }

    public void update(String newValue, String newFootnote) {
        this.value = newValue;
        this.footnote = newFootnote;
        repaint();
    }

    public void update(String newValue, String newFootnote, Color newAccent) {
        this.accent = newAccent;
        update(newValue, newFootnote);
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            UiTheme.smooth(g);
            int width = getWidth();
            int height = getHeight();

            g.setColor(UiTheme.PANEL);
            g.fillRect(0, 0, width, height);
            g.setColor(UiTheme.HAIRLINE);
            g.drawRect(0, 0, width - 1, height - 1);

            // Status spine, the same device used on every row in the case list.
            g.setColor(accent);
            g.fillRect(0, 0, 3, height);

            g.setFont(UiTheme.sans(10f, Font.BOLD));
            g.setColor(UiTheme.MUTED);
            g.drawString(caption.toUpperCase(java.util.Locale.ROOT), 16, 24);

            g.setFont(UiTheme.mono(31f, Font.BOLD));
            FontMetrics metrics = g.getFontMetrics();
            g.setColor(UiTheme.INK);
            g.drawString(value, 15, 24 + metrics.getAscent() + 6);

            if (footnote != null && !footnote.isBlank()) {
                g.setFont(UiTheme.sans(11f, Font.PLAIN));
                g.setColor(UiTheme.FAINT);
                g.drawString(footnote, 16, height - 14);
            }
        } finally {
            g.dispose();
        }
    }
}
