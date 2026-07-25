package rw.mku.baggage.ui.swing.view;

import rw.mku.baggage.application.command.RegisterCaseCommand;
import rw.mku.baggage.domain.MishandlingType;
import rw.mku.baggage.domain.Priority;
import rw.mku.baggage.domain.exception.ValidationException;
import rw.mku.baggage.ui.swing.UiTheme;

import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.ScrollPaneConstants;
import javax.swing.SpinnerDateModel;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * The case registration form.
 *
 * <p>Validation is deliberately not duplicated here. The domain value objects
 * ({@code BagTag}, {@code ContactInfo}, {@code FlightSegment} …) already enforce every rule, so
 * this form submits and then renders whatever {@link ValidationException#fieldErrors()} comes
 * back, attaching each message to its field. Re-implementing the rules in the UI would give two
 * sets of rules that drift apart, and the UI copy is the one that would be wrong.</p>
 *
 * <p>Errors appear inline beneath the offending field <em>and</em> as a summary banner, because a
 * form this long can push the failing field off screen. Clearing an error the moment the user
 * edits that field keeps stale red text from following them down the form.</p>
 */
public final class NewCaseView extends JPanel {

    private final Map<String, JComponent> fields = new LinkedHashMap<>();
    private final Map<String, JLabel> errorLabels = new LinkedHashMap<>();

    private final JTextField bagTag = textField("0731402118");
    private final JTextField passengerName = textField("Alice Mukamana");
    private final JTextField recordLocator = textField("RW7K2M");
    private final JTextField email = textField("alice@example.com");
    private final JTextField phone = textField("+250788112233");
    private final JTextField deliveryAddress = textField("14 KG 7 Ave, Kimihurura, Gasabo");
    private final JTextField documentSuffix = textField("41K");

    private final JTextField carrierCode = textField("RW");
    private final JTextField flightNumber = textField("412");
    private final JTextField originAirport = textField("KGL");
    private final JTextField destinationAirport = textField("DXB");
    private final JSpinner scheduledArrival = dateSpinner(Duration.ofHours(-3));
    private final JCheckBox hasConnection = new JCheckBox("Passenger has an onward connection");
    private final JSpinner connectionDeparture = dateSpinner(Duration.ofHours(2));

    private final JComboBox<MishandlingType> mishandlingType =
            new JComboBox<>(MishandlingType.values());
    private final JComboBox<Object> requestedPriority = new JComboBox<>();
    private final JTextArea description = textArea();
    private final JTextArea damageNotes = textArea();

    private final JLabel banner = new JLabel();
    private final JButton submit = new JButton("Register case");
    private final JButton clear = new JButton("Clear form");

    private Consumer<RegisterCaseCommand> onSubmit = command -> { };

    public NewCaseView() {
        setLayout(new BorderLayout());
        setOpaque(false);

        requestedPriority.addItem("Let the policy decide");
        for (Priority priority : Priority.values()) {
            requestedPriority.addItem(priority);
        }

        hasConnection.addActionListener(event ->
                connectionDeparture.setEnabled(hasConnection.isSelected()));
        connectionDeparture.setEnabled(false);
        // A damaged or pilfered bag needs evidence; the form says so before the service refuses.
        mishandlingType.addActionListener(event -> updateEvidenceHint());

        add(buildBanner(), BorderLayout.NORTH);
        add(buildForm(), BorderLayout.CENTER);
        add(buildActions(), BorderLayout.SOUTH);
        updateEvidenceHint();
    }

    public void onSubmit(Consumer<RegisterCaseCommand> listener) {
        this.onSubmit = listener;
    }

    // ---------------------------------------------------------------- layout

    private JComponent buildBanner() {
        banner.setFont(UiTheme.sans(12.5f, Font.PLAIN));
        banner.setForeground(UiTheme.RED);
        banner.setBorder(UiTheme.padding(0, 0, 10, 0));
        banner.setVisible(false);
        return banner;
    }

    private JComponent buildForm() {
        JPanel stack = new JPanel();
        stack.setLayout(new BoxLayout(stack, BoxLayout.Y_AXIS));
        stack.setOpaque(false);

        stack.add(section("The bag", List.of(
                row("bagTag", "Bag tag", bagTag, "Ten-digit IATA licence plate from the tag"),
                row("mishandlingType", "What happened", mishandlingType, null),
                row("description", "Description", description,
                        "Colour, size, brand and any distinguishing marks"),
                row("damageNotes", "Damage or pilferage notes", damageNotes,
                        "Required for damaged and pilfered bags"))));

        stack.add(Box.createVerticalStrut(18));
        stack.add(section("The passenger", List.of(
                row("passengerName", "Full name", passengerName, null),
                row("recordLocator", "Booking reference", recordLocator, "5-8 characters"),
                row("email", "E-mail", email, "An e-mail or a phone number is required"),
                row("phone", "Phone", phone, null),
                row("deliveryAddress", "Delivery address", deliveryAddress,
                        "Leave blank if the bag will be collected at the airport"),
                row("documentSuffix", "Document suffix", documentSuffix,
                        "Last 3-4 characters of the ID shown, used to verify release"))));

        stack.add(Box.createVerticalStrut(18));
        stack.add(section("The flight", List.of(
                row("carrierCode", "Carrier", carrierCode, "Two-character IATA code"),
                row("flightNumber", "Flight number", flightNumber, null),
                row("originAirport", "From", originAirport, "Three-letter station code"),
                row("destinationAirport", "To", destinationAirport, null),
                row("scheduledArrival", "Scheduled arrival", scheduledArrival, null),
                row("hasConnection", "", hasConnection, null),
                row("connectionDeparture", "Connection departs", connectionDeparture,
                        "Drives the connection-risk search priority"),
                row("requestedPriority", "Priority", requestedPriority,
                        "An agent may raise the computed priority, never lower it"))));

        JScrollPane scroll = new JScrollPane(stack);
        scroll.setBorder(null);
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        scroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        return scroll;
    }

    private JComponent section(String title, List<JComponent> rows) {
        JPanel panel = new JPanel();
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        panel.setBackground(UiTheme.PANEL);
        panel.setBorder(UiTheme.cardBorder());
        panel.setAlignmentX(Component.LEFT_ALIGNMENT);
        panel.setMaximumSize(new Dimension(760, Integer.MAX_VALUE));

        JLabel heading = UiTheme.caption(title);
        heading.setAlignmentX(Component.LEFT_ALIGNMENT);
        panel.add(heading);
        panel.add(Box.createVerticalStrut(10));
        rows.forEach(panel::add);
        return panel;
    }

    private JComponent row(String key, String label, JComponent field, String hint) {
        JPanel panel = new JPanel();
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        panel.setOpaque(false);
        panel.setAlignmentX(Component.LEFT_ALIGNMENT);
        panel.setBorder(UiTheme.padding(0, 0, 12, 0));
        panel.setMaximumSize(new Dimension(720, Integer.MAX_VALUE));

        if (!label.isBlank()) {
            JLabel caption = UiTheme.caption(label);
            caption.setAlignmentX(Component.LEFT_ALIGNMENT);
            panel.add(caption);
            panel.add(Box.createVerticalStrut(4));
        }

        field.setAlignmentX(Component.LEFT_ALIGNMENT);
        if (field instanceof JTextArea area) {
            JScrollPane scroll = new JScrollPane(area);
            scroll.setAlignmentX(Component.LEFT_ALIGNMENT);
            scroll.setPreferredSize(new Dimension(660, 62));
            scroll.setMaximumSize(new Dimension(660, 62));
            scroll.setBorder(javax.swing.BorderFactory.createLineBorder(UiTheme.HAIRLINE));
            panel.add(scroll);
        } else {
            field.setMaximumSize(new Dimension(660, 34));
            panel.add(field);
        }

        JLabel error = new JLabel();
        error.setFont(UiTheme.sans(11.5f, Font.PLAIN));
        error.setForeground(UiTheme.RED);
        error.setAlignmentX(Component.LEFT_ALIGNMENT);
        error.setVisible(false);
        error.setBorder(UiTheme.padding(3, 0, 0, 0));
        panel.add(error);

        if (hint != null) {
            JLabel hintLabel = new JLabel(hint);
            hintLabel.setFont(UiTheme.sans(11.5f, Font.PLAIN));
            hintLabel.setForeground(UiTheme.FAINT);
            hintLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
            hintLabel.setBorder(UiTheme.padding(3, 0, 0, 0));
            panel.add(hintLabel);
        }

        fields.put(key, field);
        errorLabels.put(key, error);
        attachClearOnEdit(key, field);
        return panel;
    }

    /** An error disappears as soon as the user edits the field it belongs to. */
    private void attachClearOnEdit(String key, JComponent field) {
        DocumentListener listener = new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                clearError(key);
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                clearError(key);
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                clearError(key);
            }
        };
        if (field instanceof JTextField textField) {
            textField.getDocument().addDocumentListener(listener);
        } else if (field instanceof JTextArea area) {
            area.getDocument().addDocumentListener(listener);
        }
    }

    private JComponent buildActions() {
        JPanel actions = new JPanel();
        actions.setLayout(new BoxLayout(actions, BoxLayout.X_AXIS));
        actions.setOpaque(false);
        actions.setBorder(UiTheme.padding(14, 0, 0, 0));

        submit.setFont(UiTheme.sans(13f, Font.BOLD));
        submit.putClientProperty("JButton.buttonType", "default");
        submit.setBackground(UiTheme.ACCENT_DIM);
        submit.setForeground(new java.awt.Color(0xEAFEFF));
        submit.addActionListener(event -> fireSubmit());

        clear.setFont(UiTheme.sans(12.5f, Font.PLAIN));
        clear.addActionListener(event -> reset());

        actions.add(submit);
        actions.add(Box.createHorizontalStrut(10));
        actions.add(clear);
        actions.add(Box.createHorizontalGlue());
        return actions;
    }

    // ---------------------------------------------------------------- behaviour

    private void updateEvidenceHint() {
        MishandlingType type = (MishandlingType) mishandlingType.getSelectedItem();
        boolean required = type != null && type.requiresEvidence();
        damageNotes.setEnabled(true);
        errorLabels.get("damageNotes").setVisible(false);
        damageNotes.setBackground(required ? new java.awt.Color(0x1B1A14) : UiTheme.PANEL);
    }

    private void fireSubmit() {
        clearErrors();
        MishandlingType type = (MishandlingType) mishandlingType.getSelectedItem();
        Priority priority = requestedPriority.getSelectedItem() instanceof Priority chosen
                ? chosen : null;

        onSubmit.accept(RegisterCaseCommand.builder()
                .bagTag(bagTag.getText())
                .passengerName(passengerName.getText())
                .recordLocator(recordLocator.getText())
                .email(blankToNull(email.getText()))
                .phone(blankToNull(phone.getText()))
                .deliveryAddress(blankToNull(deliveryAddress.getText()))
                .documentSuffix(blankToNull(documentSuffix.getText()))
                .carrierCode(carrierCode.getText())
                .flightNumber(flightNumber.getText())
                .originAirport(originAirport.getText())
                .destinationAirport(destinationAirport.getText())
                .scheduledArrival(instantOf(scheduledArrival))
                .connectionDeparture(hasConnection.isSelected() ? instantOf(connectionDeparture) : null)
                .mishandlingType(type)
                .description(description.getText())
                .damageNotes(blankToNull(damageNotes.getText()))
                .photoHashes(List.of())
                .requestedPriority(priority)
                .build());
    }

    /** Renders a validation failure: a banner plus a message under each offending field. */
    public void showValidationErrors(ValidationException failure) {
        clearErrors();
        Map<String, String> fieldErrors = failure.fieldErrors();

        if (fieldErrors.isEmpty()) {
            banner.setText(failure.getMessage());
            banner.setVisible(true);
            return;
        }

        List<String> unattached = new ArrayList<>();
        fieldErrors.forEach((field, message) -> {
            JLabel error = errorLabels.get(field);
            if (error != null) {
                error.setText(message);
                error.setVisible(true);
            } else {
                unattached.add(field + " " + message);
            }
        });

        banner.setText(unattached.isEmpty()
                ? "Some details need correcting — see the fields marked below."
                : "Some details need correcting: " + String.join("; ", unattached));
        banner.setVisible(true);

        fieldErrors.keySet().stream()
                .map(fields::get)
                .filter(java.util.Objects::nonNull)
                .findFirst()
                .ifPresent(JComponent::requestFocusInWindow);
        revalidate();
        repaint();
    }

    /** Shows a failure that is not field-specific, such as a duplicate open case. */
    public void showError(String message) {
        clearErrors();
        banner.setText(message);
        banner.setVisible(true);
    }

    private void clearError(String key) {
        JLabel error = errorLabels.get(key);
        if (error != null && error.isVisible()) {
            error.setVisible(false);
            revalidate();
            repaint();
        }
    }

    private void clearErrors() {
        banner.setVisible(false);
        errorLabels.values().forEach(label -> label.setVisible(false));
    }

    /** Empties the form after a successful registration. */
    public void reset() {
        clearErrors();
        List.of(bagTag, passengerName, recordLocator, email, phone, deliveryAddress,
                documentSuffix).forEach(field -> field.setText(""));
        carrierCode.setText("");
        flightNumber.setText("");
        originAirport.setText("");
        destinationAirport.setText("");
        description.setText("");
        damageNotes.setText("");
        hasConnection.setSelected(false);
        connectionDeparture.setEnabled(false);
        mishandlingType.setSelectedIndex(0);
        requestedPriority.setSelectedIndex(0);
        bagTag.requestFocusInWindow();
    }

    public void setBusy(boolean busy) {
        submit.setEnabled(!busy);
        submit.setText(busy ? "Registering…" : "Register case");
    }

    // ---------------------------------------------------------------- helpers

    private static JTextField textField(String placeholder) {
        JTextField field = new JTextField();
        field.putClientProperty("JTextField.placeholderText", placeholder);
        field.setFont(UiTheme.mono(13f, Font.PLAIN));
        field.setPreferredSize(new Dimension(320, 34));
        return field;
    }

    private static JTextArea textArea() {
        JTextArea area = new JTextArea(3, 40);
        area.setFont(UiTheme.sans(12.5f, Font.PLAIN));
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setBackground(UiTheme.PANEL);
        area.setForeground(UiTheme.INK);
        area.setCaretColor(UiTheme.ACCENT);
        area.setBorder(UiTheme.padding(6, 8, 6, 8));
        return area;
    }

    private static JSpinner dateSpinner(Duration offsetFromNow) {
        Calendar calendar = Calendar.getInstance();
        calendar.add(Calendar.MINUTE, (int) offsetFromNow.toMinutes());
        JSpinner spinner = new JSpinner(new SpinnerDateModel(
                calendar.getTime(), null, null, Calendar.MINUTE));
        spinner.setEditor(new JSpinner.DateEditor(spinner, "dd MMM yyyy  HH:mm"));
        spinner.setFont(UiTheme.mono(13f, Font.PLAIN));
        spinner.setPreferredSize(new Dimension(240, 34));
        spinner.setMaximumSize(new Dimension(240, 34));
        return spinner;
    }

    private static Instant instantOf(JSpinner spinner) {
        return ((Date) spinner.getValue()).toInstant();
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
