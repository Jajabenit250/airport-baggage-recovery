package rw.mku.baggage.ui.swing.component;

import rw.mku.baggage.ui.swing.UiTheme;

import javax.swing.JComponent;
import javax.swing.JLayeredPane;
import javax.swing.JRootPane;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Window;

/**
 * A transient confirmation that slides in at the bottom of the window.
 *
 * <p>Chosen over a modal dialog for anything that succeeded. A handler who has just signed for a
 * bag is holding it; making them find and click "OK" to dismiss news they already know is the
 * kind of friction that gets a system worked around. Failures still get a dialog, because those
 * need to stop the operator.</p>
 *
 * <p>Runs on a Swing {@link Timer} rather than a background thread: timer callbacks fire on the
 * event dispatch thread, which is the only thread allowed to touch these components.</p>
 */
public final class Toast extends JComponent {

    /** How the toast is coloured and what it implies. */
    public enum Kind { SUCCESS, INFO, WARNING }

    private static final int MARGIN = 24;
    private static final int VISIBLE_MILLIS = 3200;
    private static final int SLIDE_MILLIS = 180;

    private final String message;
    private final Kind kind;
    private float progress;

    private Toast(String message, Kind kind) {
        this.message = message;
        this.kind = kind;
        setOpaque(false);
    }

    /** Shows a toast over the window containing {@code anchor}. */
    public static void show(JComponent anchor, String message, Kind kind) {
        Window window = SwingUtilities.getWindowAncestor(anchor);
        if (!(window instanceof javax.swing.RootPaneContainer container)) {
            return;
        }
        JRootPane rootPane = container.getRootPane();
        JLayeredPane layers = rootPane.getLayeredPane();

        Toast toast = new Toast(message, kind);
        Dimension size = toast.measure();
        toast.setSize(size);
        layers.add(toast, JLayeredPane.POPUP_LAYER);

        int startY = layers.getHeight();
        int endY = layers.getHeight() - size.height - MARGIN;
        int x = (layers.getWidth() - size.width) / 2;
        toast.setLocation(x, startY);

        Timer slideIn = new Timer(16, null);
        long started = System.currentTimeMillis();
        slideIn.addActionListener(event -> {
            float t = Math.min(1f, (System.currentTimeMillis() - started) / (float) SLIDE_MILLIS);
            float eased = 1 - (1 - t) * (1 - t);           // ease-out quad
            toast.progress = eased;
            toast.setLocation(x, Math.round(startY + (endY - startY) * eased));
            toast.repaint();
            if (t >= 1f) {
                slideIn.stop();
            }
        });
        slideIn.start();

        Timer dismiss = new Timer(VISIBLE_MILLIS, event -> {
            layers.remove(toast);
            layers.repaint();
        });
        dismiss.setRepeats(false);
        dismiss.start();
    }

    private Dimension measure() {
        FontMetrics metrics = getFontMetrics(UiTheme.sans(13f, Font.PLAIN));
        return new Dimension(metrics.stringWidth(message) + 58, 42);
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            UiTheme.smooth(g);
            Color accent = switch (kind) {
                case SUCCESS -> UiTheme.GREEN;
                case INFO -> UiTheme.ACCENT;
                case WARNING -> UiTheme.AMBER;
            };

            g.setComposite(java.awt.AlphaComposite.getInstance(
                    java.awt.AlphaComposite.SRC_OVER, Math.max(0.05f, progress)));

            g.setColor(UiTheme.RAISED);
            g.fillRect(0, 0, getWidth(), getHeight());
            g.setColor(UiTheme.HAIRLINE);
            g.drawRect(0, 0, getWidth() - 1, getHeight() - 1);
            g.setColor(accent);
            g.fillRect(0, 0, 3, getHeight());

            g.setColor(accent);
            g.fillOval(18, getHeight() / 2 - 3, 6, 6);

            g.setFont(UiTheme.sans(13f, Font.PLAIN));
            FontMetrics metrics = g.getFontMetrics();
            g.setColor(UiTheme.INK);
            g.drawString(message, 36,
                    (getHeight() + metrics.getAscent() - metrics.getDescent()) / 2);
        } finally {
            g.dispose();
        }
    }
}
