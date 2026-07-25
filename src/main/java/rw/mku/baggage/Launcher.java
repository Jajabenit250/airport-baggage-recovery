package rw.mku.baggage;

import rw.mku.baggage.application.ApplicationContext;
import rw.mku.baggage.infrastructure.config.AppConfig;
import rw.mku.baggage.net.server.ScannerServer;
import rw.mku.baggage.ui.swing.DesktopApp;
import rw.mku.baggage.web.WebDashboardServer;

import java.util.Locale;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Main application entry point supporting multiple launch modes.
 *
 * <p>Supported modes (via command line argument):</p>
 * <ul>
 *   <li>{@code desktop} (default) — launches the Swing Operations Desktop GUI</li>
 *   <li>{@code web} — starts the embedded Tomcat Web Supervisor Dashboard (http://localhost:8080)</li>
 *   <li>{@code server} or {@code scanner} — starts the TCP Scanner server listener</li>
 *   <li>{@code all} — starts TCP Scanner server, Web Dashboard, and Swing Operations Desktop</li>
 *   <li>{@code help} — prints application usage instructions</li>
 * </ul>
 */
public final class Launcher {

    private static final Logger LOG = Logger.getLogger(Launcher.class.getName());

    private Launcher() {
    }

    public static void main(String[] args) {
        String mode = (args.length > 0) ? args[0].trim().toLowerCase(Locale.ROOT) : "desktop";

        if ("help".equals(mode) || "-h".equals(mode) || "--help".equals(mode)) {
            printUsage();
            return;
        }

        try {
            AppConfig config = AppConfig.load();
            ApplicationContext context = ApplicationContext.bootstrap(config);

            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                LOG.info("Shutting down application context...");
                try {
                    context.close();
                } catch (Exception e) {
                    LOG.log(Level.WARNING, "Error closing application context", e);
                }
            }, "app-shutdown-hook"));

            switch (mode) {
                case "server", "scanner" -> {
                    LOG.info("Starting in SERVER mode...");
                    ScannerServer server = new ScannerServer(context);
                    server.start();
                    System.out.println("Scanner TCP server listening on port "
                            + config.getInt("tcp.port", 9099, 0, 65535));
                    System.out.println("Press Ctrl+C to terminate.");
                    Thread.currentThread().join();
                }
                case "web" -> {
                    LOG.info("Starting in WEB DASHBOARD mode...");
                    WebDashboardServer webServer = new WebDashboardServer(context);
                    webServer.start();
                    System.out.println("Supervisor Web Dashboard active at http://localhost:" + webServer.port() + "/");
                    System.out.println("Press Ctrl+C to terminate.");
                    Thread.currentThread().join();
                }
                case "all" -> {
                    LOG.info("Starting in ALL mode (TCP Server + Web Dashboard + Swing Desktop)...");
                    ScannerServer server = new ScannerServer(context);
                    server.start();
                    WebDashboardServer webServer = new WebDashboardServer(context);
                    webServer.start();
                    System.out.println("Supervisor Web Dashboard active at http://localhost:" + webServer.port() + "/");
                    DesktopApp.launch(context);
                }
                case "desktop" -> {
                    LOG.info("Starting in DESKTOP mode...");
                    DesktopApp.launch(context);
                }
                default -> {
                    System.err.println("Unknown launch mode: '" + mode + "'. Defaulting to desktop mode.");
                    printUsage();
                    DesktopApp.launch(context);
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            LOG.info("Application interrupted.");
        } catch (Exception e) {
            LOG.log(Level.SEVERE, "Fatal error launching application", e);
            System.exit(1);
        }
    }

    private static void printUsage() {
        System.out.println("""
            ===================================================================
             Airport Baggage Recovery and Chain-of-Custody System
            ===================================================================
            Usage: java -jar baggage-recovery.jar [MODE]
            
            Available MODES:
              desktop (default)   Launches the Swing Operations Desktop GUI.
              web                Starts the embedded Web Supervisor Dashboard (http://localhost:8080).
              server | scanner   Starts the TCP handheld scanner server.
              all                Starts TCP Server, Web Dashboard & Desktop GUI.
              help               Prints this usage message.
            ===================================================================
            """);
    }
}
