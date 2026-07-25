package rw.mku.baggage.ui.swing.view;

import rw.mku.baggage.domain.CaseStatus;
import rw.mku.baggage.domain.Priority;
import rw.mku.baggage.domain.model.BaggageCase;
import rw.mku.baggage.domain.repository.CaseQuery;
import rw.mku.baggage.ui.swing.UiTheme;
import rw.mku.baggage.ui.swing.component.CaseCellRenderers;
import rw.mku.baggage.ui.swing.model.CaseTableModel;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.Timer;
import javax.swing.table.TableColumn;
import javax.swing.table.TableRowSorter;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

/**
 * The case list: search, filters and the results table.
 *
 * <p>A pure view. It renders what it is given, reports what the user did through callbacks, and
 * never calls a service — which is what lets the same component back the search results, the
 * overdue list and a courier's own workload with nothing but a different set of rows.</p>
 *
 * <p>The search field is debounced. Firing a query on every keystroke of a ten-digit bag tag
 * means ten database round trips and a table that flickers through nine wrong results before
 * settling on the right one; a 280 ms pause collapses that into one.</p>
 */
public final class CasesView extends JPanel {

    private static final int SEARCH_DEBOUNCE_MILLIS = 280;

    private final CaseTableModel model = new CaseTableModel();
    private final JTable table = new JTable(model);
    private final JTextField searchField = new JTextField();
    private final JComboBox<Object> statusFilter = new JComboBox<>();
    private final JComboBox<Object> priorityFilter = new JComboBox<>();
    private final JCheckBox overdueOnly = new JCheckBox("Overdue only");
    private final JLabel resultCount = UiTheme.dim("");
    private final JLabel emptyState = new JLabel();
    private final Timer debounce;

    private Consumer<CaseQuery> onQueryChanged = query -> { };
    private Consumer<BaggageCase> onSelection = baggageCase -> { };

    public CasesView() {
        setLayout(new BorderLayout());
        setOpaque(false);

        debounce = new Timer(SEARCH_DEBOUNCE_MILLIS, event -> fireQuery());
        debounce.setRepeats(false);

        add(buildFilterBar(), BorderLayout.NORTH);
        add(buildTable(), BorderLayout.CENTER);
    }

    // ---------------------------------------------------------------- construction

    private javax.swing.JComponent buildFilterBar() {
        JPanel bar = new JPanel();
        bar.setLayout(new BoxLayout(bar, BoxLayout.X_AXIS));
        bar.setOpaque(false);
        bar.setBorder(UiTheme.padding(0, 0, 14, 0));

        searchField.putClientProperty("JTextField.placeholderText",
                "Search case, bag tag, passenger or booking reference");
        searchField.putClientProperty("JTextField.showClearButton", true);
        searchField.setFont(UiTheme.mono(13f, Font.PLAIN));
        searchField.setPreferredSize(new Dimension(360, 34));
        searchField.setMaximumSize(new Dimension(460, 34));
        searchField.getDocument().addDocumentListener(new SimpleDocumentListener(debounce::restart));

        statusFilter.addItem("Any status");
        EnumSet.allOf(CaseStatus.class).forEach(statusFilter::addItem);
        styleCombo(statusFilter, 160);

        priorityFilter.addItem("Any priority");
        EnumSet.allOf(Priority.class).forEach(priorityFilter::addItem);
        styleCombo(priorityFilter, 140);

        statusFilter.addActionListener(event -> fireQuery());
        priorityFilter.addActionListener(event -> fireQuery());

        overdueOnly.setOpaque(false);
        overdueOnly.setForeground(UiTheme.MUTED);
        overdueOnly.setFont(UiTheme.sans(12.5f, Font.PLAIN));
        overdueOnly.addActionListener(event -> fireQuery());

        JButton refresh = new JButton("Refresh");
        refresh.setFont(UiTheme.sans(12.5f, Font.PLAIN));
        refresh.addActionListener(event -> fireQuery());

        bar.add(searchField);
        bar.add(Box.createHorizontalStrut(10));
        bar.add(statusFilter);
        bar.add(Box.createHorizontalStrut(8));
        bar.add(priorityFilter);
        bar.add(Box.createHorizontalStrut(12));
        bar.add(overdueOnly);
        bar.add(Box.createHorizontalGlue());
        bar.add(resultCount);
        bar.add(Box.createHorizontalStrut(12));
        bar.add(refresh);
        return bar;
    }

    private void styleCombo(JComboBox<Object> combo, int width) {
        combo.setFont(UiTheme.sans(12.5f, Font.PLAIN));
        combo.setPreferredSize(new Dimension(width, 34));
        combo.setMaximumSize(new Dimension(width, 34));
        combo.setRenderer(new javax.swing.DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(javax.swing.JList<?> list, Object value,
                                                          int index, boolean selected,
                                                          boolean focused) {
                JLabel label = (JLabel) super.getListCellRendererComponent(
                        list, value, index, selected, focused);
                label.setText(switch (value) {
                    case CaseStatus status -> status.label();
                    case Priority priority -> priority.label();
                    case null -> "";
                    default -> String.valueOf(value);
                });
                label.setFont(UiTheme.sans(12.5f, Font.PLAIN));
                label.setBorder(UiTheme.padding(4, 8, 4, 8));
                return label;
            }
        });
    }

    private javax.swing.JComponent buildTable() {
        table.setModel(model);
        table.setRowHeight(36);
        table.setShowVerticalLines(false);
        table.setIntercellSpacing(new Dimension(0, 0));
        table.setFillsViewportHeight(true);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setAutoResizeMode(JTable.AUTO_RESIZE_LAST_COLUMN);
        table.getTableHeader().setReorderingAllowed(false);
        table.getTableHeader().setFont(UiTheme.sans(10.5f, Font.BOLD));

        TableRowSorter<CaseTableModel> sorter = new TableRowSorter<>(model);
        table.setRowSorter(sorter);

        applyRenderers();

        table.getSelectionModel().addListSelectionListener(event -> {
            if (event.getValueIsAdjusting()) {
                return;
            }
            selectedCase().ifPresent(onSelection);
        });

        JScrollPane scroll = new JScrollPane(table);
        scroll.setBorder(BorderFactory.createLineBorder(UiTheme.HAIRLINE));
        scroll.getViewport().setBackground(UiTheme.PANEL);
        scroll.setBackground(UiTheme.PANEL);

        emptyState.setHorizontalAlignment(SwingConstants.CENTER);
        emptyState.setFont(UiTheme.sans(13f, Font.PLAIN));
        emptyState.setForeground(UiTheme.FAINT);
        emptyState.setVisible(false);

        JPanel container = new JPanel(new BorderLayout());
        container.setOpaque(false);
        container.add(scroll, BorderLayout.CENTER);
        container.add(emptyState, BorderLayout.SOUTH);
        return container;
    }

    private void applyRenderers() {
        for (int i = 0; i < model.getColumnCount(); i++) {
            TableColumn column = table.getColumnModel().getColumn(i);
            CaseTableModel.Column definition = model.columnAt(i);
            column.setPreferredWidth(definition.preferredWidth());

            column.setCellRenderer(switch (definition) {
                case REFERENCE -> CaseCellRenderers.reference();
                case TAG, FLIGHT, LOCATION -> CaseCellRenderers.mono(SwingConstants.LEFT);
                case STATUS, PRIORITY -> CaseCellRenderers.pill();
                case AGE -> CaseCellRenderers.age();
                case PASSENGER -> CaseCellRenderers.text(false);
                case TYPE -> CaseCellRenderers.text(true);
            });
        }
    }

    // ---------------------------------------------------------------- API

    public void onQueryChanged(Consumer<CaseQuery> listener) {
        this.onQueryChanged = listener;
    }

    public void onSelection(Consumer<BaggageCase> listener) {
        this.onSelection = listener;
    }

    /** Replaces the rows and updates the count and empty state. */
    public void setCases(List<BaggageCase> cases) {
        String previouslySelected = selectedCase()
                .map(c -> c.reference().value()).orElse(null);

        model.setRows(cases);
        resultCount.setText(cases.size() == 1 ? "1 case" : cases.size() + " cases");
        emptyState.setVisible(cases.isEmpty());
        emptyState.setText(cases.isEmpty()
                ? "No cases match these filters. Clear the search or widen the status filter."
                : "");
        emptyState.setBorder(UiTheme.padding(18, 0, 18, 0));

        // Keep the operator's place across a refresh, rather than jumping back to the top.
        if (previouslySelected != null) {
            selectByReference(previouslySelected);
        }
    }

    /** Replaces a single row after an action, without reloading the list. */
    public void replaceCase(BaggageCase updated) {
        model.replace(updated);
    }

    public void selectByReference(String reference) {
        for (int viewRow = 0; viewRow < table.getRowCount(); viewRow++) {
            int modelRow = table.convertRowIndexToModel(viewRow);
            if (model.rowAt(modelRow).reference().value().equals(reference)) {
                table.setRowSelectionInterval(viewRow, viewRow);
                table.scrollRectToVisible(table.getCellRect(viewRow, 0, true));
                return;
            }
        }
    }

    public Optional<BaggageCase> selectedCase() {
        int viewRow = table.getSelectedRow();
        if (viewRow < 0 || viewRow >= table.getRowCount()) {
            return Optional.empty();
        }
        return Optional.of(model.rowAt(table.convertRowIndexToModel(viewRow)));
    }

    public void focusSearch() {
        searchField.requestFocusInWindow();
    }

    /** Builds the query the current filter state describes. */
    public CaseQuery currentQuery() {
        Set<CaseStatus> statuses = statusFilter.getSelectedItem() instanceof CaseStatus status
                ? Set.of(status) : Set.of();
        Set<Priority> priorities = priorityFilter.getSelectedItem() instanceof Priority priority
                ? Set.of(priority) : Set.of();

        return CaseQuery.builder()
                .text(searchField.getText())
                .statuses(statuses)
                .priorities(priorities)
                .overdueOnly(overdueOnly.isSelected())
                .limit(CaseQuery.MAX_LIMIT)
                .build();
    }

    private void fireQuery() {
        onQueryChanged.accept(currentQuery());
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.setColor(UiTheme.VOID);
            g.fillRect(0, 0, getWidth(), getHeight());
        } finally {
            g.dispose();
        }
        super.paintComponent(graphics);
    }

    /** Adapter so a single lambda can serve all three document events. */
    private record SimpleDocumentListener(Runnable onChange)
            implements javax.swing.event.DocumentListener {

        @Override
        public void insertUpdate(javax.swing.event.DocumentEvent e) {
            onChange.run();
        }

        @Override
        public void removeUpdate(javax.swing.event.DocumentEvent e) {
            onChange.run();
        }

        @Override
        public void changedUpdate(javax.swing.event.DocumentEvent e) {
            onChange.run();
        }
    }
}
