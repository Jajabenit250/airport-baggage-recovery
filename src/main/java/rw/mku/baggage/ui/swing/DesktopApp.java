package rw.mku.baggage.ui.swing;

import rw.mku.baggage.application.ApplicationContext;
import rw.mku.baggage.application.dto.CaseDetail;
import rw.mku.baggage.application.security.Session;
import rw.mku.baggage.domain.Role;
import rw.mku.baggage.domain.model.BaggageCase;
import rw.mku.baggage.domain.repository.CaseQuery;
import rw.mku.baggage.ui.swing.component.SidebarNav;
import rw.mku.baggage.ui.swing.component.Toast;
import rw.mku.baggage.ui.swing.controller.OperationsController;
import rw.mku.baggage.ui.swing.view.CaseDetailPanel;
import rw.mku.baggage.ui.swing.view.CasesView;
import rw.mku.baggage.ui.swing.view.NewCaseView;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JSplitPane;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Frame;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.List;
import java.util.function.Consumer;

/**
 * Top-level application container for the Swing Operations Desktop.
 */
public final class DesktopApp {

    private DesktopApp() {
    }

    /**
     * Launches the Desktop GUI on the Event Dispatch Thread.
     */
    public static void launch(ApplicationContext context) {
        SwingUtilities.invokeLater(() -> {
            UiTheme.install();
            showLoginDialog(context, session -> showMainWindow(context, session));
        });
    }

    private static void showLoginDialog(ApplicationContext context, Consumer<Session> onLoggedIn) {
        JDialog dialog = new JDialog((Frame) null, "Sign In — Baggage Recovery System", true);
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);

        JPanel panel = new JPanel(new GridBagLayout());
        panel.setBackground(UiTheme.PANEL);
        panel.setBorder(BorderFactory.createEmptyBorder(24, 28, 24, 28));

        GridBagConstraints gbc = new GridBagConstraints();
        gbc.gridx = 0;
        gbc.gridy = 0;
        gbc.gridwidth = 2;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.insets = new Insets(0, 0, 16, 0);

        JLabel title = new JLabel("Airport Baggage Recovery");
        title.setFont(UiTheme.mono(16f, Font.BOLD));
        title.setForeground(UiTheme.ACCENT);
        panel.add(title, gbc);

        gbc.gridy++;
        JLabel subtitle = new JLabel("Sign in to access airport operations");
        subtitle.setFont(UiTheme.sans(12f, Font.PLAIN));
        subtitle.setForeground(UiTheme.MUTED);
        panel.add(subtitle, gbc);

        gbc.gridy++;
        gbc.insets = new Insets(12, 0, 4, 0);
        JLabel userLabel = UiTheme.caption("USERNAME");
        panel.add(userLabel, gbc);

        gbc.gridy++;
        gbc.insets = new Insets(0, 0, 12, 0);
        JTextField usernameField = new JTextField("c.uwase", 20);
        usernameField.setFont(UiTheme.mono(13f, Font.PLAIN));
        usernameField.setBackground(UiTheme.RAISED);
        usernameField.setForeground(UiTheme.INK);
        usernameField.setCaretColor(UiTheme.ACCENT);
        usernameField.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(UiTheme.HAIRLINE),
                BorderFactory.createEmptyBorder(6, 8, 6, 8)));
        panel.add(usernameField, gbc);

        gbc.gridy++;
        gbc.insets = new Insets(0, 0, 4, 0);
        JLabel passLabel = UiTheme.caption("PASSWORD");
        panel.add(passLabel, gbc);

        gbc.gridy++;
        gbc.insets = new Insets(0, 0, 16, 0);
        JPasswordField passwordField = new JPasswordField("Baggage#2026", 20);
        passwordField.setFont(UiTheme.mono(13f, Font.PLAIN));
        passwordField.setBackground(UiTheme.RAISED);
        passwordField.setForeground(UiTheme.INK);
        passwordField.setCaretColor(UiTheme.ACCENT);
        passwordField.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(UiTheme.HAIRLINE),
                BorderFactory.createEmptyBorder(6, 8, 6, 8)));
        panel.add(passwordField, gbc);

        gbc.gridy++;
        gbc.insets = new Insets(0, 0, 12, 0);
        JLabel errorLabel = new JLabel("");
        errorLabel.setFont(UiTheme.sans(11.5f, Font.PLAIN));
        errorLabel.setForeground(UiTheme.RED);
        errorLabel.setVisible(false);
        panel.add(errorLabel, gbc);

        gbc.gridy++;
        gbc.insets = new Insets(0, 0, 16, 0);
        JButton loginButton = new JButton("Sign In");
        loginButton.setFont(UiTheme.sans(13f, Font.BOLD));
        loginButton.setBackground(UiTheme.ACCENT);
        loginButton.setForeground(Color.BLACK);
        loginButton.setFocusPainted(false);

        Runnable performLogin = () -> {
            String user = usernameField.getText().trim();
            char[] pass = passwordField.getPassword();
            try {
                Session session = context.authentication().login(user, pass, "swing-desktop");
                dialog.dispose();
                onLoggedIn.accept(session);
            } catch (Exception ex) {
                errorLabel.setText(ex.getMessage() != null ? ex.getMessage() : "Authentication failed");
                errorLabel.setVisible(true);
                dialog.pack();
            }
        };

        loginButton.addActionListener(e -> performLogin.run());
        passwordField.addActionListener(e -> performLogin.run());
        usernameField.addActionListener(e -> performLogin.run());
        panel.add(loginButton, gbc);

        gbc.gridy++;
        gbc.insets = new Insets(8, 0, 0, 0);
        JLabel demoHint = UiTheme.dim("Quick Demo Accounts:");
        panel.add(demoHint, gbc);

        gbc.gridy++;
        gbc.insets = new Insets(4, 0, 0, 0);
        JPanel demoBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        demoBar.setOpaque(false);

        JButton cUwaseBtn = new JButton("c.uwase (Supervisor)");
        cUwaseBtn.setFont(UiTheme.sans(11f, Font.PLAIN));
        cUwaseBtn.addActionListener(e -> {
            usernameField.setText("c.uwase");
            passwordField.setText("Baggage#2026");
            performLogin.run();
        });
        demoBar.add(cUwaseBtn);

        JButton agentBtn = new JButton("e.nkurunziza (Agent)");
        agentBtn.setFont(UiTheme.sans(11f, Font.PLAIN));
        agentBtn.addActionListener(e -> {
            usernameField.setText("e.nkurunziza");
            passwordField.setText("Baggage#2026");
            performLogin.run();
        });
        demoBar.add(agentBtn);

        panel.add(demoBar, gbc);

        dialog.setContentPane(panel);
        dialog.pack();
        dialog.setLocationRelativeTo(null);
        dialog.setVisible(true);
    }

    private static void showMainWindow(ApplicationContext context, Session session) {
        JFrame frame = new JFrame("Airport Baggage Recovery System — KGL");
        frame.setDefaultCloseOperation(WindowConstants.EXIT_ON_CLOSE);
        frame.setMinimumSize(new Dimension(1100, 720));
        frame.setPreferredSize(new Dimension(1280, 800));

        OperationsController controller = new OperationsController(context, session);

        // --- Header Bar ---
        JPanel header = new JPanel(new BorderLayout());
        header.setBackground(UiTheme.VOID);
        header.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, UiTheme.HAIRLINE),
                BorderFactory.createEmptyBorder(10, 16, 10, 16)));

        JLabel brand = new JLabel("RAMP CONTROL  |  KGL AIRPORT");
        brand.setFont(UiTheme.mono(14f, Font.BOLD));
        brand.setForeground(UiTheme.ACCENT);

        JPanel userPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 12, 0));
        userPanel.setOpaque(false);

        JLabel userBadge = new JLabel("%s (%s)".formatted(session.username(), session.user().role().name()));
        userBadge.setFont(UiTheme.sans(12f, Font.PLAIN));
        userBadge.setForeground(UiTheme.INK);

        JButton signOutBtn = new JButton("Sign Out");
        signOutBtn.setFont(UiTheme.sans(11.5f, Font.PLAIN));
        signOutBtn.addActionListener(e -> {
            context.authentication().logout(session.token());
            frame.dispose();
            launch(context);
        });

        userPanel.add(userBadge);
        userPanel.add(signOutBtn);

        header.add(brand, BorderLayout.WEST);
        header.add(userPanel, BorderLayout.EAST);

        // --- Views ---
        CasesView casesView = new CasesView();
        CaseDetailPanel detailPanel = new CaseDetailPanel(session.user().role().permissions());
        NewCaseView newCaseView = new NewCaseView();

        JSplitPane splitPane = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, casesView, detailPanel);
        splitPane.setResizeWeight(0.6);
        splitPane.setDividerSize(1);

        CardLayout cardLayout = new CardLayout();
        JPanel contentCardPanel = new JPanel(cardLayout);
        contentCardPanel.add(splitPane, "cases");
        contentCardPanel.add(newCaseView, "new-case");

        // --- Root Panel ---
        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(UiTheme.VOID);

        // --- Navigation Sidebar ---
        SidebarNav nav = new SidebarNav(key -> {
            if ("all-cases".equals(key)) {
                cardLayout.show(contentCardPanel, "cases");
                controller.loadCases(CaseQuery.all(), cases -> casesView.setCases(cases),
                        err -> Toast.show(root, "Failed to load cases: " + err.getMessage(), Toast.Kind.WARNING));
            } else if ("overdue".equals(key)) {
                cardLayout.show(contentCardPanel, "cases");
                controller.loadOverdue(cases -> casesView.setCases(cases),
                        err -> Toast.show(root, "Failed to load overdue cases: " + err.getMessage(), Toast.Kind.WARNING));
            } else if ("workload".equals(key)) {
                cardLayout.show(contentCardPanel, "cases");
                controller.loadWorkload(cases -> casesView.setCases(cases),
                        err -> Toast.show(root, "Failed to load workload: " + err.getMessage(), Toast.Kind.WARNING));
            } else if ("new-case".equals(key)) {
                newCaseView.reset();
                cardLayout.show(contentCardPanel, "new-case");
            }
        });

        nav.addSection("OPERATIONS");
        nav.addItem("all-cases", "░", "All Cases");
        nav.addItem("overdue", "!", "Overdue Cases");
        nav.addItem("workload", "◷", "My Workload");

        nav.addSection("ACTIONS");
        nav.addItem("new-case", "+", "Register Bag");
        nav.addFiller();

        // --- Event Wiring ---
        casesView.onSelection(baggageCase -> {
            if (baggageCase != null) {
                controller.loadDetail(baggageCase.reference().value(),
                        detailPanel::show,
                        err -> Toast.show(root, "Failed to load detail: " + err.getMessage(), Toast.Kind.WARNING));
            } else {
                detailPanel.clear();
            }
        });

        casesView.onQueryChanged(query -> controller.loadCases(query, casesView::setCases,
                err -> Toast.show(root, "Search failed: " + err.getMessage(), Toast.Kind.WARNING)));

        newCaseView.onSubmit(cmd -> controller.registerCase(cmd, baggageCase -> {
            Toast.show(root, "Case " + baggageCase.reference().value() + " registered successfully!", Toast.Kind.SUCCESS);
            nav.select("all-cases");
        }, err -> {
            newCaseView.showError(err.getMessage());
        }));

        detailPanel.onAction(action -> {
            detailPanel.currentDetail().ifPresent(detail -> {
                String ref = detail.baggageCase().reference().value();
                switch (action) {
                    case BEGIN_SEARCH -> controller.beginSearch(ref,
                            updated -> {
                                Toast.show(root, "Search started for " + ref, Toast.Kind.SUCCESS);
                                refreshCurrentDetail(controller, ref, detailPanel, casesView);
                            },
                            err -> Toast.show(root, "Error: " + err.getMessage(), Toast.Kind.WARNING));
                    case MARK_READY -> controller.markReadyForRelease(ref,
                            updated -> {
                                Toast.show(root, "Case " + ref + " marked ready for release", Toast.Kind.SUCCESS);
                                refreshCurrentDetail(controller, ref, detailPanel, casesView);
                            },
                            err -> Toast.show(root, "Error: " + err.getMessage(), Toast.Kind.WARNING));
                    case ACCEPT_CUSTODY -> {
                        String loc = JOptionPane.showInputDialog(frame,
                                "Enter storage location code:", "Accept Custody",
                                JOptionPane.QUESTION_MESSAGE);
                        if (loc != null && !loc.trim().isEmpty()) {
                            Long expectedHolder = detail.baggageCase().custodian().orElse(null);
                            controller.acceptCustody(ref, expectedHolder,
                                    loc.trim(), "Accepted via Operations Desktop", "Desk transfer",
                                    transfer -> {
                                        Toast.show(root, "Custody accepted at " + loc, Toast.Kind.SUCCESS);
                                        refreshCurrentDetail(controller, ref, detailPanel, casesView);
                                    },
                                    err -> Toast.show(root, "Custody transfer failed: " + err.getMessage(), Toast.Kind.WARNING));
                        }
                    }
                    case EXPORT_CHAIN -> controller.exportCustodyChain(ref,
                            path -> Toast.show(root, "Custody chain exported to " + path.getFileName(), Toast.Kind.SUCCESS),
                            err -> Toast.show(root, "Export failed: " + err.getMessage(), Toast.Kind.WARNING));
                    default -> Toast.show(root, "Action " + action + " executed", Toast.Kind.INFO);
                }
            });
        });

        // --- Assembly ---
        root.add(header, BorderLayout.NORTH);
        root.add(nav, BorderLayout.WEST);
        root.add(contentCardPanel, BorderLayout.CENTER);

        frame.setContentPane(root);
        frame.pack();
        frame.setLocationRelativeTo(null);
        frame.setVisible(true);

        // Initial load
        nav.select("all-cases");
    }

    private static void refreshCurrentDetail(OperationsController controller, String ref,
                                              CaseDetailPanel detailPanel, CasesView casesView) {
        controller.loadDetail(ref, detailPanel::show, err -> { });
        controller.loadCases(CaseQuery.all(), casesView::setCases, err -> { });
    }
}
