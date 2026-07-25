package rw.mku.baggage.ui.swing.component;

import rw.mku.baggage.ui.swing.UiTheme;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JPanel;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Left-hand navigation: section headings and selectable items with a live count badge.
 *
 * <p>Selection is marked with a cyan bar in the left gutter rather than a filled background. On a
 * dark surface a filled selection competes with the status spines in the table beside it, and two
 * different things shouting in colour is how an operations screen becomes unreadable.</p>
 *
 * <p>Items are custom-painted rather than styled {@code JButton}s, because a button's focus ring,
 * hover fill and border all have to be fought off before it looks like this, and painting one is
 * less code than suppressing three.</p>
 */
public final class SidebarNav extends JPanel {

    private final List<Item> items = new ArrayList<>();
    private final Consumer<String> onSelect;
    private String selectedKey;

    public SidebarNav(Consumer<String> onSelect) {
        this.onSelect = onSelect;
        setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
        setBackground(UiTheme.PANEL);
        setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 0, 1, UiTheme.HAIRLINE),
                BorderFactory.createEmptyBorder(6, 0, 12, 0)));
        setPreferredSize(new Dimension(212, 100));
        setMinimumSize(new Dimension(212, 100));
        setMaximumSize(new Dimension(212, Integer.MAX_VALUE));
    }

    /** Adds a section heading above the following items. */
    public void addSection(String title) {
        JComponent heading = UiTheme.caption(title);
        heading.setBorder(UiTheme.padding(16, 18, 6, 12));
        heading.setAlignmentX(Component.LEFT_ALIGNMENT);
        add(heading);
    }

    /**
     * Adds a navigation item.
     *
     * @param key    identifier passed to the selection callback
     * @param glyph  a single character used as the icon, so no image assets are needed
     * @param label  visible text
     */
    public void addItem(String key, String glyph, String label) {
        Item item = new Item(key, glyph, label);
        item.setAlignmentX(Component.LEFT_ALIGNMENT);
        items.add(item);
        add(item);
        if (selectedKey == null) {
            select(key);
        }
    }

    public void addFiller() {
        add(Box.createVerticalGlue());
    }

    /** Sets the badge shown at the right of an item, or clears it with a negative value. */
    public void setBadge(String key, int count) {
        items.stream()
                .filter(item -> item.key.equals(key))
                .findFirst()
                .ifPresent(item -> {
                    item.badge = count;
                    item.repaint();
                });
    }

    public void select(String key) {
        this.selectedKey = key;
        items.forEach(JComponent::repaint);
        if (onSelect != null) {
            onSelect.accept(key);
        }
    }

    public String selectedKey() {
        return selectedKey;
    }

    /** One navigation row, painted by hand. */
    private final class Item extends JComponent {

        private final String key;
        private final String glyph;
        private final String label;
        private boolean hovered;
        private int badge = -1;

        Item(String key, String glyph, String label) {
            this.key = key;
            this.glyph = glyph;
            this.label = label;
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setPreferredSize(new Dimension(212, 38));
            setMaximumSize(new Dimension(Integer.MAX_VALUE, 38));
            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseEntered(MouseEvent e) {
                    hovered = true;
                    repaint();
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    hovered = false;
                    repaint();
                }

                @Override
                public void mouseClicked(MouseEvent e) {
                    select(key);
                }
            });
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                UiTheme.smooth(g);
                boolean selected = key.equals(selectedKey);
                int width = getWidth();
                int height = getHeight();

                if (selected) {
                    g.setColor(new Color(0x161C25));
                    g.fillRect(0, 0, width, height);
                    g.setColor(UiTheme.ACCENT);
                    g.fillRect(0, 6, 3, height - 12);
                } else if (hovered) {
                    g.setColor(new Color(0x151A22));
                    g.fillRect(0, 0, width, height);
                }

                Color foreground = selected ? UiTheme.INK : UiTheme.MUTED;

                g.setFont(UiTheme.sans(14f, Font.PLAIN));
                g.setColor(selected ? UiTheme.ACCENT : UiTheme.FAINT);
                g.drawString(glyph, 18, height / 2 + 5);

                g.setFont(UiTheme.sans(13f, selected ? Font.BOLD : Font.PLAIN));
                FontMetrics metrics = g.getFontMetrics();
                g.setColor(foreground);
                g.drawString(label, 42,
                        (height + metrics.getAscent() - metrics.getDescent()) / 2);

                if (badge >= 0) {
                    String text = badge > 99 ? "99+" : String.valueOf(badge);
                    g.setFont(UiTheme.mono(10.5f, Font.BOLD));
                    FontMetrics badgeMetrics = g.getFontMetrics();
                    int badgeWidth = badgeMetrics.stringWidth(text) + 12;
                    int badgeX = width - badgeWidth - 14;
                    int badgeY = height / 2 - 8;

                    g.setColor(selected ? UiTheme.wash(UiTheme.ACCENT, 0.18f) : new Color(0x1E242E));
                    g.fillRoundRect(badgeX, badgeY, badgeWidth, 16, 8, 8);
                    g.setColor(selected ? UiTheme.ACCENT : UiTheme.MUTED);
                    g.drawString(text, badgeX + 6, badgeY + 12);
                }
            } finally {
                g.dispose();
            }
        }
    }
}
