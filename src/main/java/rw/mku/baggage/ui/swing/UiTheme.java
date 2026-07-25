package rw.mku.baggage.ui.swing;

import com.formdev.flatlaf.FlatDarkLaf;
import rw.mku.baggage.domain.CaseStatus;
import rw.mku.baggage.domain.DeliveryStatus;
import rw.mku.baggage.domain.Priority;

import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.UIManager;
import javax.swing.border.Border;
import java.awt.Color;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.awt.RenderingHints;
import java.awt.Graphics2D;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.logging.Logger;

/**
 * The visual language of the operations desktop: "ramp control".
 *
 * <p>The reference is an airport operations room at night — near-black slate, instrument-panel
 * cyan, and data set in monospace. The monospace is not decoration: agents compare ten-digit bag
 * tags and case references character by character, and a proportional font makes {@code 0731402118}
 * and {@code 0731402113} look identical at a glance. Prose uses a humanist sans; every identifier,
 * timestamp and count uses the mono face.</p>
 *
 * <p>Colour carries meaning and nothing else. Each lifecycle state owns one hue, applied as a
 * three-pixel spine down the left edge of a row or card, so an operator scans a list by colour
 * before reading a word of it. Corners are 2px throughout — instrument panel, not consumer app —
 * with one deliberate exception: status pills are fully rounded, which marks them as a distinct
 * class of object rather than another box.</p>
 *
 * <p>Fonts are resolved from what the machine actually has, in preference order, so the desktop
 * looks considered on macOS, Windows and Linux without bundling font files into the submission.</p>
 */
public final class UiTheme {

    private static final Logger LOG = Logger.getLogger(UiTheme.class.getName());

    // ---------------------------------------------------------------- palette

    /** Page background: near-black with a cool slate cast. */
    public static final Color VOID = new Color(0x0B0E13);
    /** Panel surface sitting on the void. */
    public static final Color PANEL = new Color(0x12161D);
    /** Raised surface: cards, table headers, the selected row. */
    public static final Color RAISED = new Color(0x1A1F28);
    /** Hover and pressed states. */
    public static final Color HOVER = new Color(0x222834);
    /** One-pixel dividers. */
    public static final Color HAIRLINE = new Color(0x262D38);

    /** Primary text. */
    public static final Color INK = new Color(0xE8EDF5);
    /** Secondary text: labels, units, hints. */
    public static final Color MUTED = new Color(0x7E8B9F);
    /** Tertiary text: disabled, placeholders. */
    public static final Color FAINT = new Color(0x505C6E);

    /** Signal cyan: the single accent, used for focus, selection and primary actions. */
    public static final Color ACCENT = new Color(0x35D6E8);
    public static final Color ACCENT_DIM = new Color(0x1B7C88);

    public static final Color GREEN = new Color(0x4ED07A);
    public static final Color AMBER = new Color(0xF2B441);
    public static final Color RED = new Color(0xFF5C57);
    public static final Color VIOLET = new Color(0xA78BFA);
    public static final Color SLATE = new Color(0x6B7A90);

    // ---------------------------------------------------------------- fonts

    private static final List<String> SANS_PREFERENCE = List.of(
            "Avenir Next", "SF Pro Text", "Segoe UI Variable Text", "Segoe UI",
            "Helvetica Neue", "Ubuntu", "Cantarell", "DejaVu Sans", "SansSerif");

    private static final List<String> MONO_PREFERENCE = List.of(
            "SF Mono", "JetBrains Mono", "IBM Plex Mono", "Menlo", "Cascadia Mono",
            "Consolas", "DejaVu Sans Mono", "Monospaced");

    private static String sansFamily = "SansSerif";
    private static String monoFamily = "Monospaced";

    private UiTheme() {
    }

    // ---------------------------------------------------------------- installation

    /**
     * Installs the look and feel. Call once, on the event dispatch thread, before any window.
     *
     * <p>FlatLaf supplies the base widget set; everything below overrides it so the result is this
     * system's own design rather than a stock dark theme.</p>
     */
    public static void install() {
        try {
            FlatDarkLaf.setup();
        } catch (RuntimeException e) {
            LOG.warning("FlatLaf unavailable, falling back to the platform look and feel: " + e);
        }
        resolveFonts();

        Font uiFont = sans(13f, Font.PLAIN);
        UIManager.put("defaultFont", uiFont);

        // Surfaces
        put("Panel.background", VOID);
        put("Viewport.background", VOID);
        put("ScrollPane.background", VOID);
        put("SplitPane.background", VOID);
        put("SplitPaneDivider.draggingColor", HAIRLINE);
        put("Separator.foreground", HAIRLINE);
        put("Label.foreground", INK);
        put("Component.borderColor", HAIRLINE);
        put("Component.focusedBorderColor", ACCENT_DIM);
        put("Component.focusColor", ACCENT);
        put("Component.linkColor", ACCENT);

        // Instrument-panel geometry: sharp corners everywhere.
        UIManager.put("Component.arc", 4);
        UIManager.put("Button.arc", 4);
        UIManager.put("TextComponent.arc", 4);
        UIManager.put("ProgressBar.arc", 2);
        UIManager.put("Component.innerFocusWidth", 1);
        UIManager.put("Component.focusWidth", 1);

        // Text input
        put("TextField.background", PANEL);
        put("TextField.foreground", INK);
        put("TextField.caretForeground", ACCENT);
        put("TextField.placeholderForeground", FAINT);
        put("PasswordField.background", PANEL);
        put("PasswordField.foreground", INK);
        put("PasswordField.caretForeground", ACCENT);
        put("TextArea.background", PANEL);
        put("TextArea.foreground", INK);
        put("TextArea.caretForeground", ACCENT);
        put("FormattedTextField.background", PANEL);

        // Buttons
        put("Button.background", RAISED);
        put("Button.foreground", INK);
        put("Button.hoverBackground", HOVER);
        put("Button.pressedBackground", HAIRLINE);
        put("Button.default.background", ACCENT_DIM);
        put("Button.default.foreground", new Color(0xEAFEFF));
        put("Button.default.hoverBackground", ACCENT.darker());
        put("Button.default.focusedBackground", ACCENT_DIM);
        put("Button.default.borderColor", ACCENT_DIM);

        // Tables: the primary data surface
        put("Table.background", PANEL);
        put("Table.foreground", INK);
        put("Table.gridColor", new Color(0x1C222B));
        put("Table.selectionBackground", new Color(0x14313A));
        put("Table.selectionForeground", INK);
        put("Table.alternateRowColor", new Color(0x141922));
        put("TableHeader.background", RAISED);
        put("TableHeader.foreground", MUTED);
        put("TableHeader.separatorColor", HAIRLINE);
        put("TableHeader.bottomSeparatorColor", HAIRLINE);
        UIManager.put("Table.showVerticalLines", false);
        UIManager.put("Table.showHorizontalLines", true);
        UIManager.put("Table.rowHeight", 34);
        UIManager.put("TableHeader.height", 30);

        // Lists, combos, menus
        put("List.background", PANEL);
        put("List.selectionBackground", new Color(0x14313A));
        put("ComboBox.background", PANEL);
        put("ComboBox.buttonBackground", RAISED);
        put("ComboBox.selectionBackground", new Color(0x14313A));
        put("PopupMenu.background", RAISED);
        put("MenuItem.selectionBackground", new Color(0x14313A));

        // Scroll bars: thin, unobtrusive
        put("ScrollBar.thumb", new Color(0x2E3644));
        put("ScrollBar.hoverThumbColor", new Color(0x3C465A));
        put("ScrollBar.track", VOID);
        UIManager.put("ScrollBar.width", 10);
        UIManager.put("ScrollBar.showButtons", false);
        UIManager.put("ScrollBar.thumbArc", 8);
        UIManager.put("ScrollBar.thumbInsets", new java.awt.Insets(2, 2, 2, 2));

        // Dialogs and tooltips
        put("OptionPane.background", PANEL);
        put("OptionPane.messageForeground", INK);
        put("ToolTip.background", RAISED);
        put("ToolTip.foreground", INK);
        UIManager.put("ToolTip.border", BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(HAIRLINE),
                BorderFactory.createEmptyBorder(5, 8, 5, 8)));

        put("ProgressBar.background", RAISED);
        put("ProgressBar.foreground", ACCENT);
        put("TitlePane.background", PANEL);
        put("TitlePane.foreground", INK);
        put("TitlePane.inactiveBackground", PANEL);
        UIManager.put("TitlePane.unifiedBackground", true);

        LOG.config(() -> "UI theme installed: sans=%s mono=%s".formatted(sansFamily, monoFamily));
    }

    private static void put(String key, Color value) {
        UIManager.put(key, value);
    }

    /** Picks the best available family from each preference list. */
    private static void resolveFonts() {
        Set<String> available = new HashSet<>(Arrays.asList(
                GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()));
        sansFamily = SANS_PREFERENCE.stream().filter(available::contains).findFirst().orElse("SansSerif");
        monoFamily = MONO_PREFERENCE.stream().filter(available::contains).findFirst().orElse("Monospaced");
    }

    // ---------------------------------------------------------------- fonts

    public static Font sans(float size, int style) {
        return new Font(sansFamily, style, Math.round(size)).deriveFont(size);
    }

    /** Monospace, used for every identifier, timestamp and figure. */
    public static Font mono(float size, int style) {
        return new Font(monoFamily, style, Math.round(size)).deriveFont(size);
    }

    /** Small letter-spaced label, used above fields and figures. */
    public static JLabel caption(String text) {
        JLabel label = new JLabel(text.toUpperCase(java.util.Locale.ROOT));
        label.setFont(sans(10.5f, Font.BOLD));
        label.setForeground(MUTED);
        label.putClientProperty("FlatLaf.styleClass", "small");
        return label;
    }

    public static JLabel heading(String text) {
        JLabel label = new JLabel(text);
        label.setFont(sans(19f, Font.BOLD));
        label.setForeground(INK);
        return label;
    }

    public static JLabel body(String text) {
        JLabel label = new JLabel(text);
        label.setFont(sans(13f, Font.PLAIN));
        label.setForeground(INK);
        return label;
    }

    public static JLabel dim(String text) {
        JLabel label = new JLabel(text);
        label.setFont(sans(12f, Font.PLAIN));
        label.setForeground(MUTED);
        return label;
    }

    /** Monospace value label, for tags, references and timestamps. */
    public static JLabel data(String text) {
        JLabel label = new JLabel(text);
        label.setFont(mono(13f, Font.PLAIN));
        label.setForeground(INK);
        return label;
    }

    // ---------------------------------------------------------------- semantic colour

    /** The hue that owns a lifecycle state. */
    public static Color colourOf(CaseStatus status) {
        return switch (status) {
            case REPORTED -> SLATE;
            case SEARCHING -> AMBER;
            case LOCATED -> ACCENT;
            case IN_CUSTODY -> VIOLET;
            case READY_FOR_RELEASE -> new Color(0x5AC8F5);
            case RELEASED -> GREEN;
            case CLOSED -> FAINT;
        };
    }

    public static Color colourOf(Priority priority) {
        return switch (priority) {
            case LOW -> SLATE;
            case STANDARD -> new Color(0x8FA0B6);
            case HIGH -> AMBER;
            case CRITICAL -> RED;
        };
    }

    public static Color colourOf(DeliveryStatus status) {
        return switch (status) {
            case PENDING -> SLATE;
            case ASSIGNED -> ACCENT;
            case IN_TRANSIT -> VIOLET;
            case DELIVERED -> GREEN;
            case FAILED -> RED;
            case CANCELLED -> FAINT;
        };
    }

    /** Same hue at low alpha, for the fill behind a pill or spine. */
    public static Color wash(Color colour, float alpha) {
        return new Color(colour.getRed(), colour.getGreen(), colour.getBlue(),
                Math.round(Math.clamp(alpha, 0f, 1f) * 255));
    }

    // ---------------------------------------------------------------- surfaces

    /** A panel card: flat surface, hairline border, generous inner padding. */
    public static JPanel card() {
        JPanel panel = new JPanel();
        panel.setBackground(PANEL);
        panel.setBorder(cardBorder());
        return panel;
    }

    public static Border cardBorder() {
        return BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(HAIRLINE),
                BorderFactory.createEmptyBorder(16, 18, 16, 18));
    }

    public static Border padding(int top, int left, int bottom, int right) {
        return BorderFactory.createEmptyBorder(top, left, bottom, right);
    }

    /** Hairline rule, used to separate stacked sections. */
    public static JComponent rule() {
        JPanel line = new JPanel();
        line.setBackground(HAIRLINE);
        line.setPreferredSize(new java.awt.Dimension(1, 1));
        line.setMaximumSize(new java.awt.Dimension(Integer.MAX_VALUE, 1));
        return line;
    }

    /** Enables the antialiasing every custom painter in this package relies on. */
    public static void smooth(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,
                RenderingHints.VALUE_TEXT_ANTIALIAS_LCD_HRGB);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
    }

    /**
     * Paints the faint plotting grid that gives the void background its depth.
     *
     * <p>Two-pixel-wide lines at four percent opacity: legible as texture, invisible as content.
     * Without it a full-screen dark panel reads as a hole in the display.</p>
     */
    public static void paintGrid(Graphics2D g, int width, int height) {
        g.setColor(new Color(0xFF, 0xFF, 0xFF, 6));
        int step = 28;
        for (int x = 0; x < width; x += step) {
            g.drawLine(x, 0, x, height);
        }
        for (int y = 0; y < height; y += step) {
            g.drawLine(0, y, width, y);
        }
    }

    public static String sansFamily() {
        return sansFamily;
    }

    public static String monoFamily() {
        return monoFamily;
    }
}
