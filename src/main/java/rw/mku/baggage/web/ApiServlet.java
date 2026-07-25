package rw.mku.baggage.web;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import rw.mku.baggage.application.ApplicationContext;
import rw.mku.baggage.application.ReportingService;
import rw.mku.baggage.application.dto.CaseDetail;
import rw.mku.baggage.application.dto.RecoveryStatistics;
import rw.mku.baggage.application.security.Session;
import rw.mku.baggage.domain.CaseStatus;
import rw.mku.baggage.domain.Priority;
import rw.mku.baggage.domain.model.BaggageCase;
import rw.mku.baggage.domain.model.CustodyTransfer;
import rw.mku.baggage.domain.repository.CaseQuery;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Set;

/**
 * REST/JSON Servlet exposing authorized baggage operations, statistics and reports.
 */
public final class ApiServlet extends HttpServlet {

    private final ApplicationContext context;

    public ApiServlet(ApplicationContext context) {
        this.context = context;
    }

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp)
            throws ServletException, IOException {
        Session session = getSession(req);
        if (session == null || !session.isValidAt(Instant.now())) {
            resp.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            resp.getWriter().write("{\"error\":\"Unauthorized — please log in\"}");
            return;
        }

        String path = req.getPathInfo();
        if (path == null) path = "/cases";

        try {
            if (path.startsWith("/export/cases")) {
                resp.setContentType("text/csv");
                resp.setHeader("Content-Disposition", "attachment; filename=\"cases_export.csv\"");
                Instant from = Instant.now().minus(Duration.ofDays(30));
                Instant to = Instant.now().plus(Duration.ofDays(1));
                String csv = context.reporting().exportCasesCsv(session, from, to);
                resp.getWriter().write(csv);
                return;
            }

            if (path.startsWith("/export/custody/")) {
                String ref = path.substring("/export/custody/".length()).trim();
                resp.setContentType("text/csv");
                resp.setHeader("Content-Disposition", "attachment; filename=\"custody_%s.csv\"".formatted(ref));
                String csv = context.reporting().exportCustodyChainCsv(session, ref);
                resp.getWriter().write(csv);
                return;
            }

            resp.setContentType("application/json");
            resp.setCharacterEncoding("UTF-8");

            if ("/stats".equals(path)) {
                Instant from = Instant.now().minus(Duration.ofDays(7));
                Instant to = Instant.now().plus(Duration.ofDays(1));
                RecoveryStatistics stats = context.reporting().statistics(session, from, to);
                resp.getWriter().write(toJsonStats(stats));
                return;
            }

            if ("/overdue".equals(path)) {
                List<BaggageCase> overdue = context.reporting().overdueSearches(session);
                resp.getWriter().write(toJsonCases(overdue));
                return;
            }

            if ("/exceptions".equals(path)) {
                var exceptions = context.reporting().custodyExceptions(session);
                resp.getWriter().write(toJsonExceptions(exceptions));
                return;
            }

            if (path.startsWith("/cases/") && path.length() > 7) {
                String ref = path.substring("/cases/".length()).trim();
                CaseDetail detail = context.cases().detail(session, ref);
                resp.getWriter().write(toJsonDetail(detail));
                return;
            }

            // /cases (Search & Filter)
            String q = req.getParameter("query");
            String status = req.getParameter("status");
            String priority = req.getParameter("priority");
            boolean overdueOnly = "true".equalsIgnoreCase(req.getParameter("overdue"));

            CaseQuery.Builder builder = CaseQuery.builder();
            if (q != null && !q.isBlank()) builder.text(q.trim());
            if (status != null && !status.isBlank() && !"ANY".equalsIgnoreCase(status)) {
                try { builder.statuses(Set.of(CaseStatus.valueOf(status.trim().toUpperCase()))); } catch (Exception ignored) { }
            }
            if (priority != null && !priority.isBlank() && !"ANY".equalsIgnoreCase(priority)) {
                try { builder.priorities(Set.of(Priority.valueOf(priority.trim().toUpperCase()))); } catch (Exception ignored) { }
            }
            if (overdueOnly) builder.overdueOnly(true);

            List<BaggageCase> cases = context.cases().search(session, builder.build());
            resp.getWriter().write(toJsonCases(cases));

        } catch (Exception e) {
            resp.setStatus(HttpServletResponse.SC_BAD_REQUEST);
            resp.getWriter().write("{\"error\":\"%s\"}".formatted(escapeJson(e.getMessage())));
        }
    }

    private Session getSession(HttpServletRequest req) {
        HttpSession httpSession = req.getSession(false);
        return (httpSession != null) ? (Session) httpSession.getAttribute(AuthServlet.SESSION_KEY) : null;
    }

    private String toJsonCases(List<BaggageCase> list) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < list.size(); i++) {
            BaggageCase c = list.get(i);
            sb.append("""
                {"reference":"%s","tag":"%s","passenger":"%s","flight":"%s","status":"%s","statusLabel":"%s","priority":"%s","mishandling":"%s","reportedAt":"%s"}
                """.formatted(
                    c.reference().value(),
                    c.bagTag().formatted(),
                    escapeJson(c.passenger().displayName()),
                    c.flight().designator(),
                    c.status().name(),
                    c.status().label(),
                    c.priority().name(),
                    c.mishandlingType().label(),
                    DateTimeFormatter.ISO_INSTANT.format(c.reportedAt())
            ).trim());
            if (i < list.size() - 1) sb.append(",");
        }
        sb.append("]");
        return sb.toString();
    }

    private String toJsonDetail(CaseDetail detail) {
        BaggageCase c = detail.baggageCase();
        StringBuilder custodyJson = new StringBuilder("[");
        List<CustodyTransfer> chain = detail.custodyChain();
        for (int i = 0; i < chain.size(); i++) {
            CustodyTransfer link = chain.get(i);
            custodyJson.append("""
                {"toCustodian":"%s","location":"%s","device":"%s","time":"%s","note":"%s"}
                """.formatted(
                    escapeJson(detail.nameOf(link.toCustodian())),
                    link.locationCode(),
                    link.deviceId(),
                    DateTimeFormatter.ISO_INSTANT.format(link.occurredAt()),
                    escapeJson(link.remark().orElse(""))
            ).trim());
            if (i < chain.size() - 1) custodyJson.append(",");
        }
        custodyJson.append("]");

        return """
            {"reference":"%s","tag":"%s","passenger":"%s","locator":"%s","flight":"%s","route":"%s","status":"%s","statusLabel":"%s","priority":"%s","mishandling":"%s","holder":"%s","location":"%s","custody":%s}
            """.formatted(
                c.reference().value(),
                c.bagTag().formatted(),
                escapeJson(c.passenger().displayName()),
                c.passenger().recordLocator(),
                c.flight().designator(),
                c.flight().route(),
                c.status().name(),
                c.status().label(),
                c.priority().name(),
                c.mishandlingType().label(),
                escapeJson(detail.currentCustodianName().orElse("Nobody")),
                c.location().orElse("Unknown"),
                custodyJson.toString()
        ).trim();
    }

    private String toJsonStats(RecoveryStatistics stats) {
        StringBuilder bandsJson = new StringBuilder("[");
        for (int i = 0; i < stats.ageingBands().size(); i++) {
            var band = stats.ageingBands().get(i);
            bandsJson.append("{\"label\":\"%s\",\"count\":%d}".formatted(band.label(), band.openCases()));
            if (i < stats.ageingBands().size() - 1) bandsJson.append(",");
        }
        bandsJson.append("]");

        return """
            {"totalCases":%d,"openCases":%d,"releasedCases":%d,"overdueCount":%d,"custodyTransfers":%d,"scans":%d,"ageingBands":%s,"avgRecoveryHours":%s}
            """.formatted(
                stats.totalCases(),
                stats.openCases(),
                stats.releasedCases(),
                stats.overdueCases(),
                stats.custodyTransfers(),
                stats.scansRecorded(),
                bandsJson.toString(),
                stats.average().map(d -> String.valueOf(d.toHours())).orElse("null")
        ).trim();
    }

    private String toJsonExceptions(List<ReportingService.CustodyException> exceptions) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < exceptions.size(); i++) {
            var ex = exceptions.get(i);
            sb.append("""
                {"reference":"%s","holder":"%s","idleHours":%d}
                """.formatted(ex.baggageCase().reference().value(), escapeJson(ex.holderName()), ex.duration().toHours()).trim());
            if (i < exceptions.size() - 1) sb.append(",");
        }
        sb.append("]");
        return sb.toString();
    }

    private static String escapeJson(String raw) {
        if (raw == null) return "";
        return raw.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n");
    }
}
