package rw.mku.baggage.reporting;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import rw.mku.baggage.application.ApplicationContext;
import rw.mku.baggage.application.dto.RecoveryStatistics;
import rw.mku.baggage.application.security.Session;
import rw.mku.baggage.domain.Role;
import rw.mku.baggage.domain.model.PasswordHash;
import rw.mku.baggage.domain.model.User;
import rw.mku.baggage.infrastructure.config.AppConfig;

import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("Java 21 Stream Aggregation & CSV Export Reporting Tests")
class StreamReportingTest {

    private ApplicationContext context;
    private Session supervisorSession;

    @BeforeEach
    void setUp() throws Exception {
        AppConfig config = AppConfig.load();
        context = ApplicationContext.bootstrap(config);

        Instant now = Instant.now();
        PasswordHash hash = new PasswordHash("pbkdf2-sha256$210000$c2FsdA==$aGFzaA==");
        User supervisor = new User(1L, "c.uwase", "Clarisse Uwase",
                Role.SUPERVISOR, hash, true, now, now);

        supervisorSession = new Session("token-sup", supervisor, "web",
                now, now, now.plusSeconds(3600), now.plusSeconds(28800));
    }

    @AfterEach
    void tearDown() throws Exception {
        if (context != null) {
            context.close();
        }
    }

    @Test
    @DisplayName("Aggregates statistics for seeded database window")
    void testRecoveryStatisticsAggregation() {
        Instant from = Instant.now().minus(Duration.ofDays(30));
        Instant to = Instant.now().plus(Duration.ofDays(1));

        RecoveryStatistics stats = context.reporting().statistics(supervisorSession, from, to);

        assertNotNull(stats);
        assertTrue(stats.totalCases() >= 4, "Seeded dataset must have at least 4 baggage cases");
        assertNotNull(stats.ageingBands());
        assertFalse(stats.ageingBands().isEmpty());
    }

    @Test
    @DisplayName("Empty date window returns valid empty statistics without dividing by zero")
    void testEmptyWindowStatistics() {
        Instant from = Instant.now().plus(Duration.ofDays(100));
        Instant to = Instant.now().plus(Duration.ofDays(101));

        RecoveryStatistics stats = context.reporting().statistics(supervisorSession, from, to);

        assertNotNull(stats);
        assertEquals(0, stats.totalCases());
        assertTrue(stats.average().isEmpty(), "Average recovery time must be empty when no cases released");
    }

    @Test
    @DisplayName("Generates non-empty CSV report export")
    void testExportCasesCsv() {
        Instant from = Instant.now().minus(Duration.ofDays(30));
        Instant to = Instant.now().plus(Duration.ofDays(1));

        String csv = context.reporting().exportCasesCsv(supervisorSession, from, to);

        assertNotNull(csv);
        assertTrue(csv.startsWith("case_reference,bag_tag,passenger"), "CSV header must match expected schema");
        assertTrue(csv.contains("KGL-2026-000001"));
    }
}
