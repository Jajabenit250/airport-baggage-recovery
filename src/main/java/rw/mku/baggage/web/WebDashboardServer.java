package rw.mku.baggage.web;

import org.apache.catalina.Context;
import org.apache.catalina.startup.Tomcat;
import rw.mku.baggage.application.ApplicationContext;
import rw.mku.baggage.infrastructure.config.AppConfig;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Embedded Tomcat 10 HTTP Server manager for the Jakarta Servlet Supervisor Web Dashboard.
 */
public final class WebDashboardServer implements AutoCloseable {

    private static final Logger LOG = Logger.getLogger(WebDashboardServer.class.getName());

    private final ApplicationContext context;
    private final String host;
    private final int port;
    private Tomcat tomcat;

    public WebDashboardServer(ApplicationContext context) {
        AppConfig config = context.config();
        this.context = context;
        this.host = config.get("web.host", "127.0.0.1");
        this.port = config.getInt("web.port", 8080, 0, 65535);
    }

    /**
     * Binds HTTP port and starts the embedded Servlet container.
     */
    public synchronized void start() {
        if (tomcat != null) {
            throw new IllegalStateException("Web dashboard server is already running");
        }

        try {
            Path tempDir = Files.createTempDirectory("baggage-tomcat");
            tempDir.toFile().deleteOnExit();

            tomcat = new Tomcat();
            tomcat.setBaseDir(tempDir.toAbsolutePath().toString());
            tomcat.setHostname(host);
            tomcat.setPort(port);
            tomcat.getConnector(); // Initializes the default HTTP connector

            Context ctx = tomcat.addContext("", new File(tempDir.toFile(), "webapps").getAbsolutePath());

            // Mount Servlets
            Tomcat.addServlet(ctx, "dashboardServlet", new DashboardServlet());
            ctx.addServletMappingDecoded("/", "dashboardServlet");

            Tomcat.addServlet(ctx, "authServlet", new AuthServlet(context));
            ctx.addServletMappingDecoded("/auth/*", "authServlet");

            Tomcat.addServlet(ctx, "apiServlet", new ApiServlet(context));
            ctx.addServletMappingDecoded("/api/*", "apiServlet");

            tomcat.start();
            LOG.info(() -> "Supervisor Web Dashboard listening on http://%s:%d/".formatted(host, port));
        } catch (Exception e) {
            LOG.log(Level.SEVERE, "Failed to start embedded Tomcat Web Server on port " + port, e);
            stop();
            throw new RuntimeException("Could not start Web Dashboard Server", e);
        }
    }

    @Override
    public synchronized void close() {
        stop();
    }

    public synchronized void stop() {
        if (tomcat != null) {
            try {
                tomcat.stop();
                tomcat.destroy();
                LOG.info("Supervisor Web Dashboard server stopped.");
            } catch (Exception e) {
                LOG.log(Level.WARNING, "Error stopping embedded Tomcat Web Server", e);
            } finally {
                tomcat = null;
            }
        }
    }

    public int port() {
        return port;
    }
}
