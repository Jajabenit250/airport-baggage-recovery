package rw.mku.baggage.ui.swing.component;

import rw.mku.baggage.domain.CaseStatus;
import rw.mku.baggage.domain.Priority;
import rw.mku.baggage.ui.swing.UiTheme;
import rw.mku.baggage.ui.swing.model.CaseTableModel;

import javax.swing.JLabel;
import javax.swing.JTable;
import javax.swing.SwingConstants;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableCellRenderer;
import java.awt.Color;
import java.awt.Component;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.time.Duration;

/**
 * Cell renderers for the case table.
 *
 * <p>Three jobs, each of which a default renderer gets wrong for this data:</p>
 * <ul>
 *   <li><b>Identifiers in monospace.</b> Bag tags and case references are compared digit by
 *       digit; a proportional font makes two different tags look the same.</li>
 *   <li><b>Status and priority as painted pills</b> rather than text, so a full screen of rows is
 *       scannable by shape and colour.</li>
 *   <li><b>The status spine</b> on the first column, which turns the left gutter into a colour
 *       index of the whole list.</li>
 * </ul>
 *
 * <p>Renderers are shared, stateless-per-call components — the standard Swing "rubber stamp"
 * contract. Allocating a component per cell would show up immediately when a supervisor scrolls
 * five hundred rows.</p>
 */
public final class CaseCellRenderers {

    private CaseCellRenderers() {
    }

    /** Monospace text, for identifiers and figures that must line up column-wise. */
    public static TableCellRenderer mono(int alignment) {
        return new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable table, Object value,
                                                           boolean selected, boolean focused,
                                                           int row, int column) {
                JLabel label = (JLabel) super.getTableCellRendererComponent(
                        table, value, selected, focused, row, column);
                label.setFont(UiTheme.mono(12.5f, Font.PLAIN));
                label.setHorizontalAlignment(alignment);
                label.setForeground(UiTheme.INK);
                label.setBorder(UiTheme.padding(0, 10, 0, 10));
                return label;
            }
        };
    }

    /** Monospace identifier column carrying the row's status spine. */
    public static TableCellRenderer reference() {
        return new SpineRenderer();
    }

    /** Plain proportional text, muted. */
    public static TableCellRenderer text(boolean muted) {
        return new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable table, Object value,
                                                           boolean selected, boolean focused,
                                                           int row, int column) {
                JLabel label = (JLabel) super.getTableCellRendererComponent(
                        table, value, selected, focused, row, column);
                label.setFont(UiTheme.sans(12.5f, Font.PLAIN));
                label.setForeground(muted && !selected ? UiTheme.MUTED : UiTheme.INK);
                label.setBorder(UiTheme.padding(0, 10, 0, 10));
                return label;
            }
        };
    }

    /** Duration column: monospace, and amber once a case has been open longer than a day. */
    public static TableCellRenderer age() {
        return new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable table, Object value,
                                                           boolean selected, boolean focused,
                                                           int row, int column) {
                JLabel label = (JLabel) super.getTableCellRendererComponent(
                        table, value, selected, focused, row, column);
                Duration duration = value instanceof Duration d ? d : Duration.ZERO;
                label.setText(CaseTableModel.formatAge(duration));
                label.setFont(UiTheme.mono(12.5f, Font.PLAIN));
                label.setHorizontalAlignment(SwingConstants.RIGHT);
                label.setBorder(UiTheme.padding(0, 10, 0, 14));
                if (!selected) {
                    label.setForeground(duration.toHours() >= 48 ? UiTheme.RED
                            : duration.toHours() >= 24 ? UiTheme.AMBER : UiTheme.MUTED);
                }
                return label;
            }
        };
    }

    /** Status and priority pills, painted rather than composed. */
    public static TableCellRenderer pill() {
        return new PillRenderer();
    }

    // ---------------------------------------------------------------- implementations

    /** Reference column: monospace text plus the status spine in the gutter. */
    private static final class SpineRenderer extends DefaultTableCellRenderer {

        private transient Color spine = UiTheme.SLATE;

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value,
                                                       boolean selected, boolean focused,
                                                       int row, int column) {
            super.getTableCellRendererComponent(table, value, selected, focused, row, column);
            setFont(UiTheme.mono(12.5f, Font.BOLD));
            setBorder(UiTheme.padding(0, 14, 0, 10));
            setForeground(UiTheme.INK);

            // Look the status up from the model so the spine always matches the row's real state,
            // regardless of how the user has sorted or reordered the columns.
            spine = statusOf(table, row).map(UiTheme::colourOf).orElse(UiTheme.SLATE);
            return this;
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                UiTheme.smooth(g);
                g.setColor(getBackground());
                g.fillRect(0, 0, getWidth(), getHeight());
                Pill.paintSpine(g, spine, getHeight());
            } finally {
                g.dispose();
            }
            setOpaque(false);
            super.paintComponent(graphics);
            setOpaque(true);
        }
    }

    /** Paints a {@link Pill} for a {@link CaseStatus} or {@link Priority} value. */
    private static final class PillRenderer extends DefaultTableCellRenderer {

        private transient String label = "";
        private transient Color colour = UiTheme.SLATE;

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value,
                                                       boolean selected, boolean focused,
                                                       int row, int column) {
            super.getTableCellRendererComponent(table, "", selected, focused, row, column);
            switch (value) {
                case CaseStatus status -> {
                    label = status.label();
                    colour = UiTheme.colourOf(status);
                }
                case Priority priority -> {
                    label = priority.label();
                    colour = UiTheme.colourOf(priority);
                }
                case null -> {
                    label = "";
                    colour = UiTheme.SLATE;
                }
                default -> {
                    label = String.valueOf(value);
                    colour = UiTheme.SLATE;
                }
            }
            return this;
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                UiTheme.smooth(g);
                g.setColor(getBackground());
                g.fillRect(0, 0, getWidth(), getHeight());
                if (!label.isEmpty()) {
                    Pill.paint(g, label, colour, 10, getHeight() / 2);
                }
            } finally {
                g.dispose();
            }
        }
    }

    private static java.util.Optional<CaseStatus> statusOf(JTable table, int viewRow) {
        for (int column = 0; column < table.getColumnCount(); column++) {
            Object value = table.getValueAt(viewRow, column);
            if (value instanceof CaseStatus status) {
                return java.util.Optional.of(status);
            }
        }
        return java.util.Optional.empty();
    }
}
