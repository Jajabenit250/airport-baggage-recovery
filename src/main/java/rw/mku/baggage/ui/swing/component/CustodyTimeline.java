package rw.mku.baggage.ui.swing.component;

import rw.mku.baggage.ui.swing.UiTheme;

import javax.swing.JComponent;
import javax.swing.Scrollable;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.geom.Path2D;
import java.util.ArrayList;
import java.util.List;

/**
 * The chain of custody drawn as a navigation chart: a vertical rail with diamond waypoints.
 *
 * <p>The diamond is borrowed from aeronautical charts, where it marks a reporting point — which
 * is exactly what a custody link is. Diamonds rather than circles because the whole interface is
 * built from right angles and a rotated square belongs to that vocabulary in a way a circle does
 * not; and because an outlined diamond and a filled one are distinguishable at 9px, which lets
 * the current holder be marked without a legend.</p>
 *
 * <p>A custody chain read as a table hides the thing that matters — the <em>gaps</em>. Drawn as a
 * rail, a bag that sat with one handler for nine hours is a long empty stretch of line, and the
 * eye finds it before the timestamps are read.</p>
 */
public final class CustodyTimeline extends JComponent implements Scrollable {

    private static final int RAIL_X = 26;
    private static final int ROW_HEIGHT = 62;
    private static final int DIAMOND = 11;

    /**
     * One point on the rail.
     *
     * @param title    what happened, e.g. "Accepted by Jean Bosco Habimana"
     * @param subtitle where and on what device
     * @param stamp    formatted timestamp, set in monospace
     * @param note     optional remark captured at the handover
     * @param colour   semantic hue for the marker
     * @param current  true for the final link, drawn filled and haloed
     * @param warning  true to flag the gap before this point as unusually long
     */
    public record Waypoint(String title, String subtitle, String stamp, String note,
                           Color colour, boolean current, boolean warning) {
    }

    private final List<Waypoint> waypoints = new ArrayList<>();

    public CustodyTimeline() {
        setOpaque(false);
        setBorder(UiTheme.padding(10, 4, 10, 8));
    }

    public void setWaypoints(List<Waypoint> points) {
        waypoints.clear();
        waypoints.addAll(points);
        revalidate();
        repaint();
    }

    public boolean isEmpty() {
        return waypoints.isEmpty();
    }

    @Override
    public Dimension getPreferredSize() {
        int height = Math.max(120, waypoints.size() * ROW_HEIGHT + 30);
        return new Dimension(520, height);
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            UiTheme.smooth(g);

            if (waypoints.isEmpty()) {
                g.setFont(UiTheme.sans(13f, Font.PLAIN));
                g.setColor(UiTheme.FAINT);
                g.drawString("No custody has been recorded for this bag yet.", 16, 34);
                return;
            }

            int top = 22;

            // The rail itself, drawn once behind every marker.
            g.setColor(UiTheme.HAIRLINE);
            g.setStroke(new BasicStroke(1.5f));
            g.drawLine(RAIL_X, top, RAIL_X, top + (waypoints.size() - 1) * ROW_HEIGHT);

            for (int i = 0; i < waypoints.size(); i++) {
                Waypoint point = waypoints.get(i);
                int y = top + i * ROW_HEIGHT;

                // A flagged gap is drawn on the segment leading into this point, in amber.
                if (point.warning() && i > 0) {
                    g.setColor(UiTheme.wash(UiTheme.AMBER, 0.7f));
                    g.setStroke(new BasicStroke(2f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER,
                            1f, new float[] { 4f, 4f }, 0f));
                    g.drawLine(RAIL_X, y - ROW_HEIGHT, RAIL_X, y);
                    g.setStroke(new BasicStroke(1.5f));
                }

                if (point.current()) {
                    g.setColor(UiTheme.wash(point.colour(), 0.18f));
                    g.fillOval(RAIL_X - 13, y - 13, 26, 26);
                }
                paintDiamond(g, RAIL_X, y, point.colour(), point.current());

                int textX = RAIL_X + 24;
                g.setFont(UiTheme.sans(13f, Font.BOLD));
                g.setColor(UiTheme.INK);
                g.drawString(point.title(), textX, y + 4);

                g.setFont(UiTheme.mono(11f, Font.PLAIN));
                FontMetrics monoMetrics = g.getFontMetrics();
                g.setColor(UiTheme.MUTED);
                int stampWidth = monoMetrics.stringWidth(point.stamp());
                g.drawString(point.stamp(), Math.max(textX, getWidth() - stampWidth - 12), y + 4);

                g.setFont(UiTheme.sans(11.5f, Font.PLAIN));
                g.setColor(UiTheme.MUTED);
                g.drawString(point.subtitle(), textX, y + 21);

                if (point.note() != null && !point.note().isBlank()) {
                    g.setFont(UiTheme.sans(11.5f, Font.ITALIC));
                    g.setColor(UiTheme.FAINT);
                    g.drawString("“" + point.note() + "”", textX, y + 37);
                }
            }
        } finally {
            g.dispose();
        }
    }

    /** A waypoint marker: outlined for a historical link, filled for the current holder. */
    private static void paintDiamond(Graphics2D g, int cx, int cy, Color colour, boolean filled) {
        Path2D diamond = new Path2D.Double();
        diamond.moveTo(cx, cy - DIAMOND / 2.0);
        diamond.lineTo(cx + DIAMOND / 2.0, cy);
        diamond.lineTo(cx, cy + DIAMOND / 2.0);
        diamond.lineTo(cx - DIAMOND / 2.0, cy);
        diamond.closePath();

        if (filled) {
            g.setColor(colour);
            g.fill(diamond);
        } else {
            g.setColor(UiTheme.VOID);
            g.fill(diamond);
            g.setColor(colour);
            g.setStroke(new BasicStroke(1.8f));
            g.draw(diamond);
        }
    }

    // ---------------------------------------------------------------- Scrollable

    @Override
    public Dimension getPreferredScrollableViewportSize() {
        return new Dimension(520, 320);
    }

    @Override
    public int getScrollableUnitIncrement(Rectangle visibleRect, int orientation, int direction) {
        return ROW_HEIGHT / 2;
    }

    @Override
    public int getScrollableBlockIncrement(Rectangle visibleRect, int orientation, int direction) {
        return visibleRect.height;
    }

    /** Track the viewport width so the right-aligned timestamps stay against the edge. */
    @Override
    public boolean getScrollableTracksViewportWidth() {
        return true;
    }

    @Override
    public boolean getScrollableTracksViewportHeight() {
        return false;
    }
}
