package rw.mku.baggage.ui.swing.model;

import rw.mku.baggage.application.dto.RecoveryStatistics;
import rw.mku.baggage.domain.model.BaggageCase;

import javax.swing.table.AbstractTableModel;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Table model for the case list — the M in this screen's MVC.
 *
 * <p>Holds domain objects and exposes typed column values; it contains no SQL, no service call
 * and no formatting decision beyond what a cell needs. The view renders, the controller loads,
 * and this only answers questions about rows. Keeping it that narrow is what lets the same model
 * back the search results, the overdue list and a courier's own workload without change.</p>
 *
 * <p>{@link #getColumnClass} returns the real types so the renderers can switch on them and
 * sorting compares values rather than their rendered strings — otherwise "10 minutes" would sort
 * before "9 hours".</p>
 */
public final class CaseTableModel extends AbstractTableModel {

    /** Column definitions, kept in one place so the view cannot drift from the model. */
    public enum Column {
        REFERENCE("Case", 140),
        TAG("Bag tag", 118),
        PASSENGER("Passenger", 170),
        FLIGHT("Flight", 90),
        TYPE("Type", 96),
        STATUS("Status", 150),
        PRIORITY("Priority", 108),
        AGE("Age", 92),
        LOCATION("Location", 118);

        private final String title;
        private final int preferredWidth;

        Column(String title, int preferredWidth) {
            this.title = title;
            this.preferredWidth = preferredWidth;
        }

        public String title() {
            return title;
        }

        public int preferredWidth() {
            return preferredWidth;
        }
    }

    private static final Column[] COLUMNS = Column.values();

    private final List<BaggageCase> rows = new ArrayList<>();
    private Instant asOf = Instant.now();

    public void setRows(List<BaggageCase> cases) {
        rows.clear();
        rows.addAll(cases);
        asOf = Instant.now();
        fireTableDataChanged();
    }

    public BaggageCase rowAt(int viewIndex) {
        return rows.get(viewIndex);
    }

    public Optional<BaggageCase> findByReference(String reference) {
        return rows.stream()
                .filter(c -> c.reference().value().equals(reference))
                .findFirst();
    }

    /** Replaces one row in place, so a refreshed case does not reload the whole table. */
    public void replace(BaggageCase updated) {
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i).reference().equals(updated.reference())) {
                rows.set(i, updated);
                fireTableRowsUpdated(i, i);
                return;
            }
        }
    }

    public List<BaggageCase> rows() {
        return List.copyOf(rows);
    }

    public boolean isEmpty() {
        return rows.isEmpty();
    }

    @Override
    public int getRowCount() {
        return rows.size();
    }

    @Override
    public int getColumnCount() {
        return COLUMNS.length;
    }

    @Override
    public String getColumnName(int column) {
        return COLUMNS[column].title();
    }

    public Column columnAt(int index) {
        return COLUMNS[index];
    }

    /**
     * Real types, not strings.
     *
     * <p>The status and priority columns return their enums so the renderer can look up the
     * semantic colour, and the age column returns a {@link java.time.Duration} so sorting is
     * chronological rather than alphabetical.</p>
     */
    @Override
    public Class<?> getColumnClass(int column) {
        return switch (COLUMNS[column]) {
            case STATUS -> rw.mku.baggage.domain.CaseStatus.class;
            case PRIORITY -> rw.mku.baggage.domain.Priority.class;
            case AGE -> java.time.Duration.class;
            default -> String.class;
        };
    }

    @Override
    public boolean isCellEditable(int rowIndex, int columnIndex) {
        // The table is a read surface; edits go through explicit dialogs that can validate.
        return false;
    }

    @Override
    public Object getValueAt(int rowIndex, int columnIndex) {
        BaggageCase row = rows.get(rowIndex);
        return switch (COLUMNS[columnIndex]) {
            case REFERENCE -> row.reference().value();
            case TAG -> row.bagTag().formatted();
            case PASSENGER -> row.passenger().displayName();
            case FLIGHT -> row.flight().designator();
            case TYPE -> row.mishandlingType().label();
            case STATUS -> row.status();
            case PRIORITY -> row.priority();
            case AGE -> row.age(asOf);
            case LOCATION -> row.location().orElse("—");
        };
    }

    /** Compact age rendering used by the cell renderer: {@code 4h 12m}. */
    public static String formatAge(java.time.Duration duration) {
        return RecoveryStatistics.formatDuration(duration);
    }
}
