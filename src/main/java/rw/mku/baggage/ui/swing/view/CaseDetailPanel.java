package rw.mku.baggage.ui.swing.view;

import rw.mku.baggage.application.dto.CaseDetail;
import rw.mku.baggage.application.dto.RecoveryStatistics;
import rw.mku.baggage.domain.CaseStatus;
import rw.mku.baggage.domain.Permission;
import rw.mku.baggage.domain.model.BaggageCase;
import rw.mku.baggage.domain.model.CustodyTransfer;
import rw.mku.baggage.ui.swing.UiTheme;
import rw.mku.baggage.ui.swing.component.CustodyTimeline;
import rw.mku.baggage.ui.swing.component.Pill;
import rw.mku.baggage.ui.swing.component.TagChip;

import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.ScrollPaneConstants;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.time.Duration;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * The detail side of the case screen: identity, passenger, custody rail and the actions
 * available right now.
 *
 * <p>The action bar is the part worth explaining. Rather than showing every button and disabling
 * most of them, it shows only what the case's current state and the operator's permissions
 * actually allow. A handler looking at a bag they cannot release sees no release button at all,
 * which is both less to read and impossible to misinterpret; the guard rules live in one table
 * ({@link #actionDefinitions()}) so the UI cannot drift from the state machine it mirrors.</p>
 *
 * <p>The panel never calls a service. Each button hands its case reference to a callback and the
 * controller does the rest, off the event dispatch thread.</p>
 */
public final class CaseDetailPanel extends JPanel {

    private static final DateTimeFormatter STAMP =
            DateTimeFormatter.ofPattern("dd MMM HH:mm").withZone(ZoneId.systemDefault());

    /** Gap after which an unmoved bag is flagged on the timeline. */
    private static final Duration STALE_CUSTODY = Duration.ofHours(12);

    private final Set<Permission> permissions;

    private final TagChip tagChip = new TagChip("—", "bag tag", UiTheme.SLATE);
    private final Pill.Label statusPill = new Pill.Label("—", UiTheme.SLATE);
    private final Pill.Label priorityPill = new Pill.Label("—", UiTheme.SLATE);
    private final JLabel referenceLabel = UiTheme.data("—");
    private final JLabel typeLabel = UiTheme.dim("");
    private final CustodyTimeline timeline = new CustodyTimeline();
    private final JPanel facts = new JPanel(new GridBagLayout());
    private final JPanel actionBar = new JPanel();
    private final JLabel placeholder = new JLabel(
            "Select a case to see its chain of custody.", JLabel.CENTER);
    private final JPanel content = new JPanel(new BorderLayout());

    private CaseDetail current;
    private Consumer<Action> onAction = action -> { };

    /** Something the operator asked to do with the selected case. */
    public enum Action {
        BEGIN_SEARCH, ACCEPT_CUSTODY, MARK_READY, RELEASE, RETURN_TO_CUSTODY,
        CLOSE_CASE, EXPORT_CHAIN, CHANGE_PRIORITY
    }

    public CaseDetailPanel(Set<Permission> permissions) {
        this.permissions = Set.copyOf(permissions);
        setLayout(new BorderLayout());
        setBackground(UiTheme.PANEL);
        setBorder(javax.swing.BorderFactory.createMatteBorder(0, 1, 0, 0, UiTheme.HAIRLINE));
        setPreferredSize(new Dimension(430, 100));
        setMinimumSize(new Dimension(360, 100));

        placeholder.setFont(UiTheme.sans(13f, Font.PLAIN));
        placeholder.setForeground(UiTheme.FAINT);
        placeholder.setBorder(UiTheme.padding(40, 20, 20, 20));

        content.setOpaque(false);
        content.add(buildHeader(), BorderLayout.NORTH);
        content.add(buildBody(), BorderLayout.CENTER);
        content.add(buildActionBar(), BorderLayout.SOUTH);
        content.setVisible(false);

        add(placeholder, BorderLayout.NORTH);
        add(content, BorderLayout.CENTER);
    }

    public void onAction(Consumer<Action> listener) {
        this.onAction = listener;
    }

    // ---------------------------------------------------------------- layout

    private JComponent buildHeader() {
        JPanel header = new JPanel();
        header.setLayout(new BoxLayout(header, BoxLayout.Y_AXIS));
        header.setOpaque(false);
        header.setBorder(UiTheme.padding(18, 20, 14, 20));

        referenceLabel.setFont(UiTheme.mono(17f, Font.BOLD));
        referenceLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        tagChip.setAlignmentX(Component.LEFT_ALIGNMENT);
        typeLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        JPanel pills = new JPanel();
        pills.setLayout(new BoxLayout(pills, BoxLayout.X_AXIS));
        pills.setOpaque(false);
        pills.setAlignmentX(Component.LEFT_ALIGNMENT);
        pills.add(statusPill);
        pills.add(Box.createHorizontalStrut(8));
        pills.add(priorityPill);
        pills.add(Box.createHorizontalGlue());

        header.add(referenceLabel);
        header.add(Box.createVerticalStrut(10));
        header.add(tagChip);
        header.add(Box.createVerticalStrut(12));
        header.add(pills);
        header.add(Box.createVerticalStrut(8));
        header.add(typeLabel);
        return header;
    }

    private JComponent buildBody() {
        facts.setOpaque(false);
        facts.setBorder(UiTheme.padding(4, 20, 12, 20));

        JPanel timelineSection = new JPanel(new BorderLayout());
        timelineSection.setOpaque(false);
        timelineSection.setBorder(UiTheme.padding(6, 16, 6, 12));
        JLabel heading = UiTheme.caption("Chain of custody");
        heading.setBorder(UiTheme.padding(0, 4, 6, 0));
        timelineSection.add(heading, BorderLayout.NORTH);
        timelineSection.add(timeline, BorderLayout.CENTER);

        JPanel stack = new JPanel();
        stack.setLayout(new BoxLayout(stack, BoxLayout.Y_AXIS));
        stack.setOpaque(false);
        facts.setAlignmentX(Component.LEFT_ALIGNMENT);
        timelineSection.setAlignmentX(Component.LEFT_ALIGNMENT);
        stack.add(facts);
        stack.add(UiTheme.rule());
        stack.add(timelineSection);
        stack.add(Box.createVerticalGlue());

        JScrollPane scroll = new JScrollPane(stack);
        scroll.setBorder(null);
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        scroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        return scroll;
    }

    private JComponent buildActionBar() {
        actionBar.setLayout(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT, 8, 10));
        actionBar.setOpaque(true);
        actionBar.setBackground(UiTheme.RAISED);
        actionBar.setBorder(javax.swing.BorderFactory.createMatteBorder(1, 0, 0, 0, UiTheme.HAIRLINE));
        return actionBar;
    }

    // ---------------------------------------------------------------- population

    /** Renders a case. Must be called on the event dispatch thread. */
    public void show(CaseDetail detail) {
        this.current = detail;
        BaggageCase baggageCase = detail.baggageCase();

        placeholder.setVisible(false);
        content.setVisible(true);

        referenceLabel.setText(baggageCase.reference().value());
        tagChip.update(baggageCase.bagTag().formatted(), "bag tag",
                UiTheme.colourOf(baggageCase.status()));
        statusPill.update(baggageCase.status().label(), UiTheme.colourOf(baggageCase.status()));
        priorityPill.update(baggageCase.priority().label() + " priority",
                UiTheme.colourOf(baggageCase.priority()));
        typeLabel.setText(baggageCase.mishandlingType().label() + " · "
                + baggageCase.status().description());

        populateFacts(detail);
        populateTimeline(detail);
        populateActions(baggageCase);

        revalidate();
        repaint();
    }

    public void clear() {
        current = null;
        content.setVisible(false);
        placeholder.setVisible(true);
        revalidate();
        repaint();
    }

    public Optional<CaseDetail> currentDetail() {
        return Optional.ofNullable(current);
    }

    private void populateFacts(CaseDetail detail) {
        facts.removeAll();
        BaggageCase baggageCase = detail.baggageCase();

        int row = 0;
        row = addFact(row, "Passenger", baggageCase.passenger().displayName(), false);
        row = addFact(row, "Booking", baggageCase.passenger().recordLocator(), true);
        row = addFact(row, "Flight", baggageCase.flight().designator() + "  "
                + baggageCase.flight().route(), true);
        row = addFact(row, "Reported", STAMP.format(baggageCase.reportedAt()), true);
        row = addFact(row, "Open for",
                RecoveryStatistics.formatDuration(baggageCase.age(java.time.Instant.now())), true);
        row = addFact(row, "Held by", detail.currentCustodianName().orElse("Nobody"), false);
        row = addFact(row, "Location", baggageCase.location().orElse("Unknown"), true);
        row = addFact(row, "Description", baggageCase.description(), false);

        baggageCase.evidence().ifPresent(evidence ->
                addFact(999, "Evidence", "%s (%d photograph%s)".formatted(
                        evidence.notes(), evidence.photoCount(),
                        evidence.photoCount() == 1 ? "" : "s"), false));

        detail.release().ifPresent(receipt -> {
            addFact(1000, "Receipt", receipt.receiptCode(), true);
            if (receipt.isExceptional()) {
                addFact(1001, "Exception", receipt.reason().orElse(""), false);
            }
        });
        facts.revalidate();
        facts.repaint();
    }

    private int addFact(int row, String label, String value, boolean mono) {
        GridBagConstraints labelConstraints = new GridBagConstraints();
        labelConstraints.gridx = 0;
        labelConstraints.gridy = row;
        labelConstraints.anchor = GridBagConstraints.NORTHWEST;
        labelConstraints.insets = new Insets(6, 0, 0, 14);
        facts.add(UiTheme.caption(label), labelConstraints);

        JLabel valueLabel = mono ? UiTheme.data(value) : UiTheme.body(value);
        valueLabel.setFont(mono ? UiTheme.mono(12.5f, Font.PLAIN) : UiTheme.sans(12.5f, Font.PLAIN));
        // Long values wrap instead of stretching the panel past the split divider.
        if (value.length() > 46) {
            valueLabel.setText("<html><body style='width:230px'>"
                    + escapeHtml(value) + "</body></html>");
        }

        GridBagConstraints valueConstraints = new GridBagConstraints();
        valueConstraints.gridx = 1;
        valueConstraints.gridy = row;
        valueConstraints.weightx = 1;
        valueConstraints.anchor = GridBagConstraints.NORTHWEST;
        valueConstraints.fill = GridBagConstraints.HORIZONTAL;
        valueConstraints.insets = new Insets(6, 0, 0, 0);
        facts.add(valueLabel, valueConstraints);
        return row + 1;
    }

    private void populateTimeline(CaseDetail detail) {
        List<CustodyTimeline.Waypoint> points = new ArrayList<>();
        BaggageCase baggageCase = detail.baggageCase();

        points.add(new CustodyTimeline.Waypoint(
                "Case opened by " + baggageCase.openedBy(),
                baggageCase.mishandlingType().label() + " reported at the service desk",
                STAMP.format(baggageCase.reportedAt()), null,
                UiTheme.SLATE, false, false));

        List<CustodyTransfer> chain = detail.custodyChain();
        for (int i = 0; i < chain.size(); i++) {
            CustodyTransfer link = chain.get(i);
            boolean last = i == chain.size() - 1;

            // Flag an unusually long gap since the previous link: a bag that sat untouched.
            Duration gap = i == 0
                    ? Duration.between(baggageCase.reportedAt(), link.occurredAt())
                    : Duration.between(chain.get(i - 1).occurredAt(), link.occurredAt());

            points.add(new CustodyTimeline.Waypoint(
                    (link.isInitialAcceptance() ? "Accepted by " : "Handed to ")
                            + detail.nameOf(link.toCustodian()),
                    "%s · device %s".formatted(link.locationCode(), link.deviceId()),
                    STAMP.format(link.occurredAt()),
                    link.remark().orElse(null),
                    UiTheme.VIOLET,
                    last && baggageCase.status().holdsPhysicalBag(),
                    gap.compareTo(STALE_CUSTODY) > 0));
        }

        detail.release().ifPresent(receipt -> points.add(new CustodyTimeline.Waypoint(
                receipt.isExceptional() ? "Released on supervisor approval" : "Released to passenger",
                "Receipt " + receipt.receiptCode(),
                STAMP.format(receipt.releasedAt()),
                receipt.reason().orElse(null),
                UiTheme.GREEN, true, false)));

        timeline.setWaypoints(points);
    }

    // ---------------------------------------------------------------- actions

    /**
     * The action table: for each action, the states it applies to and the permission it needs.
     *
     * <p>Written as data rather than as a run of {@code if} statements so that the rules can be
     * read in one place and compared against the state machine they mirror.</p>
     */
    private List<ActionDefinition> actionDefinitions() {
        return List.of(
                new ActionDefinition(Action.BEGIN_SEARCH, "Start search",
                        EnumSet.of(CaseStatus.REPORTED), Permission.CASE_UPDATE, true),
                new ActionDefinition(Action.ACCEPT_CUSTODY, "Accept custody",
                        EnumSet.of(CaseStatus.LOCATED, CaseStatus.IN_CUSTODY),
                        Permission.CUSTODY_TRANSFER, true),
                new ActionDefinition(Action.MARK_READY, "Ready for release",
                        EnumSet.of(CaseStatus.IN_CUSTODY), Permission.CUSTODY_TRANSFER, false),
                new ActionDefinition(Action.RELEASE, "Release to passenger",
                        EnumSet.of(CaseStatus.READY_FOR_RELEASE), Permission.RELEASE_STANDARD, true),
                new ActionDefinition(Action.RETURN_TO_CUSTODY, "Verification failed",
                        EnumSet.of(CaseStatus.READY_FOR_RELEASE), Permission.CUSTODY_TRANSFER, false),
                new ActionDefinition(Action.CHANGE_PRIORITY, "Change priority",
                        EnumSet.complementOf(EnumSet.of(CaseStatus.CLOSED)),
                        Permission.CASE_UPDATE, false),
                new ActionDefinition(Action.CLOSE_CASE, "Close case",
                        EnumSet.complementOf(EnumSet.of(CaseStatus.CLOSED)),
                        Permission.CASE_CLOSE, false),
                new ActionDefinition(Action.EXPORT_CHAIN, "Export chain",
                        EnumSet.allOf(CaseStatus.class), Permission.REPORT_EXPORT, false));
    }

    private void populateActions(BaggageCase baggageCase) {
        actionBar.removeAll();
        Predicate<ActionDefinition> available = definition ->
                definition.states().contains(baggageCase.status())
                        && permissions.contains(definition.permission());

        List<ActionDefinition> applicable = actionDefinitions().stream().filter(available).toList();

        if (applicable.isEmpty()) {
            JLabel none = UiTheme.dim("No actions available for this case in your role.");
            none.setBorder(UiTheme.padding(2, 6, 2, 6));
            actionBar.add(none);
        } else {
            for (ActionDefinition definition : applicable) {
                JButton button = new JButton(definition.label());
                button.setFont(UiTheme.sans(12.5f, definition.primary() ? Font.BOLD : Font.PLAIN));
                button.setFocusPainted(false);
                if (definition.primary()) {
                    button.putClientProperty("JButton.buttonType", "default");
                    button.setBackground(UiTheme.ACCENT_DIM);
                    button.setForeground(new java.awt.Color(0xEAFEFF));
                }
                button.addActionListener(event -> onAction.accept(definition.action()));
                actionBar.add(button);
            }
        }
        actionBar.revalidate();
        actionBar.repaint();
    }

    /**
     * One row of the action table.
     *
     * @param action     what the button asks the controller to do
     * @param label      button text
     * @param states     lifecycle states the action applies to
     * @param permission permission the operator must hold
     * @param primary    true for the action the operator most likely wants next
     */
    private record ActionDefinition(Action action, String label, Set<CaseStatus> states,
                                    Permission permission, boolean primary) {
    }

    private static String escapeHtml(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
