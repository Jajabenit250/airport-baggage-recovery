package rw.mku.baggage.web;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import rw.mku.baggage.application.ApplicationContext;
import rw.mku.baggage.application.security.Session;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Handles web authentication (sign-in / sign-out) for the Supervisor Web Dashboard.
 */
public final class AuthServlet extends HttpServlet {

    public static final String SESSION_KEY = "baggage.web.session";
    private final ApplicationContext context;

    public AuthServlet(ApplicationContext context) {
        this.context = context;
    }

    @Override
    protected void doPost(HttpServletRequest req, HttpServletResponse resp)
            throws ServletException, IOException {
        resp.setContentType("application/json");
        resp.setCharacterEncoding("UTF-8");

        String path = req.getPathInfo();
        if ("/logout".equals(path)) {
            HttpSession httpSession = req.getSession(false);
            if (httpSession != null) {
                Session userSession = (Session) httpSession.getAttribute(SESSION_KEY);
                if (userSession != null) {
                    try {
                        context.authentication().logout(userSession.token());
                    } catch (Exception ignored) { }
                }
                httpSession.invalidate();
            }
            resp.getWriter().write("{\"success\":true}");
            return;
        }

        String username = req.getParameter("username");
        String password = req.getParameter("password");

        if (username == null || password == null) {
            // Read JSON body if query parameters were not supplied
            String body = new String(req.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            username = extractJsonField(body, "username");
            password = extractJsonField(body, "password");
        }

        if (username == null || password == null) {
            resp.setStatus(HttpServletResponse.SC_BAD_REQUEST);
            resp.getWriter().write("{\"error\":\"Username and password are required\"}");
            return;
        }

        try {
            Session userSession = context.authentication().login(
                    username.trim(), password.toCharArray(), "web-dashboard");
            
            HttpSession httpSession = req.getSession(true);
            httpSession.setAttribute(SESSION_KEY, userSession);

            resp.getWriter().write("""
                {"success":true,"token":"%s","username":"%s","role":"%s"}
                """.formatted(userSession.token(), userSession.username(), userSession.user().role().name()).trim());
        } catch (Exception e) {
            resp.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            resp.getWriter().write("{\"error\":\"%s\"}".formatted(escapeJson(e.getMessage())));
        }
    }

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp)
            throws ServletException, IOException {
        resp.setContentType("application/json");
        resp.setCharacterEncoding("UTF-8");

        HttpSession httpSession = req.getSession(false);
        Session userSession = (httpSession != null) ? (Session) httpSession.getAttribute(SESSION_KEY) : null;

        if (userSession != null && userSession.isValidAt(java.time.Instant.now())) {
            resp.getWriter().write("""
                {"authenticated":true,"username":"%s","role":"%s"}
                """.formatted(userSession.username(), userSession.user().role().name()).trim());
        } else {
            resp.getWriter().write("{\"authenticated\":false}");
        }
    }

    private static String extractJsonField(String json, String field) {
        if (json == null || !json.contains("\"" + field + "\"")) {
            return null;
        }
        try {
            int idx = json.indexOf("\"" + field + "\"");
            int colon = json.indexOf(":", idx);
            int startQuote = json.indexOf("\"", colon);
            int endQuote = json.indexOf("\"", startQuote + 1);
            return json.substring(startQuote + 1, endQuote);
        } catch (Exception e) {
            return null;
        }
    }

    private static String escapeJson(String raw) {
        if (raw == null) return "";
        return raw.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n");
    }
}
