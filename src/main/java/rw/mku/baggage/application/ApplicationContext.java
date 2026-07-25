package rw.mku.baggage.application;

import rw.mku.baggage.application.security.PasswordHasher;
import rw.mku.baggage.domain.event.CaseEventListener;
import rw.mku.baggage.domain.event.CaseEventPublisher;
import rw.mku.baggage.domain.notification.DashboardNotificationChannel;
import rw.mku.baggage.domain.notification.EmailNotificationChannel;
import rw.mku.baggage.domain.notification.NotificationChannel;
import rw.mku.baggage.domain.notification.SmsNotificationChannel;
import rw.mku.baggage.domain.repository.AuditEventRepository;
import rw.mku.baggage.domain.repository.BaggageCaseRepository;
import rw.mku.baggage.domain.repository.CustodyTransferRepository;
import rw.mku.baggage.domain.repository.DeliveryTaskRepository;
import rw.mku.baggage.domain.repository.PassengerRepository;
import rw.mku.baggage.domain.repository.ReleaseRecordRepository;
import rw.mku.baggage.domain.repository.ScanEventRepository;
import rw.mku.baggage.domain.repository.StorageLocationRepository;
import rw.mku.baggage.domain.repository.UserRepository;
import rw.mku.baggage.infrastructure.config.AppConfig;
import rw.mku.baggage.infrastructure.logging.Logging;
import rw.mku.baggage.infrastructure.notification.FileOutbox;
import rw.mku.baggage.infrastructure.persistence.Database;
import rw.mku.baggage.infrastructure.persistence.JdbcAuditEventRepository;
import rw.mku.baggage.infrastructure.persistence.JdbcBaggageCaseRepository;
import rw.mku.baggage.infrastructure.persistence.JdbcCustodyTransferRepository;
import rw.mku.baggage.infrastructure.persistence.JdbcDeliveryTaskRepository;
import rw.mku.baggage.infrastructure.persistence.JdbcPassengerRepository;
import rw.mku.baggage.infrastructure.persistence.JdbcReleaseRecordRepository;
import rw.mku.baggage.infrastructure.persistence.JdbcScanEventRepository;
import rw.mku.baggage.infrastructure.persistence.JdbcStorageLocationRepository;
import rw.mku.baggage.infrastructure.persistence.JdbcUserRepository;
import rw.mku.baggage.infrastructure.persistence.SchemaBootstrap;
import rw.mku.baggage.infrastructure.security.LoginThrottle;
import rw.mku.baggage.infrastructure.security.Pbkdf2PasswordHasher;
import rw.mku.baggage.infrastructure.security.SessionManager;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;

/**
 * Composition root: the one place that knows which concrete class implements what.
 *
 * <p>Dependency injection here is constructor injection by hand, no container. Every service
 * receives its collaborators as constructor arguments and stores them in {@code final} fields, so
 * nothing reaches for a global, nothing can be half-initialised, and a test can build any service
 * with fakes in three lines. The wiring being explicit is the point: reading this file tells you
 * the whole dependency graph, which a reflective container hides.</p>
 *
 * <p>Dependencies only ever point inward. This class (application layer) may name infrastructure
 * classes; no domain or application type does.</p>
 */
public final class ApplicationContext implements AutoCloseable {

    private static final Logger LOG = Logger.getLogger(ApplicationContext.class.getName());

    private final AppConfig config;
    private final Database database;

    private final BaggageCaseRepository caseRepository;
    private final PassengerRepository passengerRepository;
    private final ScanEventRepository scanRepository;
    private final CustodyTransferRepository custodyRepository;
    private final ReleaseRecordRepository releaseRepository;
    private final DeliveryTaskRepository deliveryRepository;
    private final StorageLocationRepository locationRepository;
    private final UserRepository userRepository;
    private final AuditEventRepository auditRepository;

    private final PasswordHasher passwordHasher;
    private final SessionManager sessionManager;
    private final CaseEventPublisher eventPublisher;
    private final DashboardNotificationChannel dashboardAlerts;

    private final AuthenticationService authenticationService;
    private final CaseService caseService;
    private final CustodyService custodyService;
    private final DeliveryService deliveryService;
    private final ReportingService reportingService;

    private final List<CaseEventPublisher.Subscription> subscriptions = new ArrayList<>();

    private ApplicationContext(AppConfig config) {
        this.config = config;

        // ---- infrastructure -------------------------------------------------
        this.database = Database.from(config);
        new SchemaBootstrap(database).run();

        this.caseRepository = new JdbcBaggageCaseRepository(database);
        this.passengerRepository = new JdbcPassengerRepository(database);
        this.scanRepository = new JdbcScanEventRepository(database);
        this.custodyRepository = new JdbcCustodyTransferRepository(database);
        this.releaseRepository = new JdbcReleaseRecordRepository(database);
        this.deliveryRepository = new JdbcDeliveryTaskRepository(database);
        this.locationRepository = new JdbcStorageLocationRepository(database);
        this.userRepository = new JdbcUserRepository(database);
        this.auditRepository = new JdbcAuditEventRepository(database);

        this.passwordHasher = new Pbkdf2PasswordHasher(config.getInt(
                "security.pbkdf2.iterations", Pbkdf2PasswordHasher.DEFAULT_ITERATIONS,
                10_000, 2_000_000));
        this.sessionManager = SessionManager.from(config);
        LoginThrottle throttle = new LoginThrottle(
                config.getInt("security.login.max.attempts", 5, 1, 100),
                config.getDuration("security.login.lockout", Duration.ofMinutes(10)),
                Duration.ofMinutes(15));

        // ---- cross-cutting --------------------------------------------------
        AuditTrail auditTrail = new AuditTrail(auditRepository);
        this.eventPublisher = new CaseEventPublisher();
        this.dashboardAlerts = new DashboardNotificationChannel(
                config.getInt("notification.dashboard.capacity", 100, 10, 5000));

        Path outbox = config.getPath("notification.outbox", "logs/notifications.log");
        List<NotificationChannel> channels = List.of(
                new EmailNotificationChannel(
                        config.get("notification.email.from", "baggage-recovery@example"),
                        new FileOutbox(outbox, "email")),
                new SmsNotificationChannel(new FileOutbox(outbox, "sms")),
                dashboardAlerts);
        register(new NotificationDispatcher(channels));

        // ---- services -------------------------------------------------------
        this.authenticationService = new AuthenticationService(database, userRepository,
                passwordHasher, sessionManager, throttle, auditTrail);

        this.caseService = new CaseService(database, caseRepository, passengerRepository,
                scanRepository, custodyRepository, releaseRepository, deliveryRepository,
                locationRepository, userRepository,
                PolicyFactory.searchPriorityPolicy(config), eventPublisher, auditTrail,
                config.get("station.code", "KGL"));

        this.custodyService = new CustodyService(database, caseRepository, scanRepository,
                custodyRepository, releaseRepository, locationRepository, userRepository,
                PolicyFactory.releasePolicy(config), eventPublisher, auditTrail);

        this.deliveryService = new DeliveryService(database, deliveryRepository, caseRepository,
                userRepository, PolicyFactory.deliveryRoutingPolicy(config), custodyService,
                auditTrail, config.getDuration("delivery.service.level", Duration.ofHours(24)));

        this.reportingService = new ReportingService(database, caseRepository, custodyRepository,
                scanRepository, releaseRepository, auditRepository, userRepository,
                ageingBands(config), config.getPath("report.export.directory", "exports"));

        LOG.info(() -> "Application context ready (database " + database.safeUrl() + ")");
    }

    /**
     * Builds the context and, when enabled and the database is empty, loads demonstration data.
     */
    public static ApplicationContext bootstrap(AppConfig config) {
        Logging.configure(config);
        ApplicationContext context = new ApplicationContext(config);
        if (config.getBoolean("demo.seed.enabled", true)) {
            new DemoDataSeeder(context).seedIfEmpty();
        }
        return context;
    }

    /** Parses {@code report.ageing.bands=6,12,24,48,72} into ordered durations. */
    private static List<Duration> ageingBands(AppConfig config) {
        String raw = config.get("report.ageing.bands", "6,12,24,48,72");
        List<Duration> bands = new ArrayList<>();
        for (String token : raw.split(",")) {
            String trimmed = token.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            try {
                long hours = Long.parseLong(trimmed);
                if (hours <= 0) {
                    throw new NumberFormatException(trimmed);
                }
                bands.add(Duration.ofHours(hours));
            } catch (NumberFormatException e) {
                throw new AppConfig.ConfigurationException(
                        "report.ageing.bands must be a comma-separated list of positive hour "
                                + "counts, but contained '" + trimmed + "'");
            }
        }
        if (bands.isEmpty()) {
            throw new AppConfig.ConfigurationException("report.ageing.bands must list at least one band");
        }
        bands.sort(Duration::compareTo);
        return bands;
    }

    /** Subscribes a listener and remembers the subscription so {@link #close()} can detach it. */
    public void register(CaseEventListener listener) {
        subscriptions.add(eventPublisher.subscribe(listener));
    }

    // ------------------------------------------------------------------ accessors

    public AppConfig config() {
        return config;
    }

    public Database database() {
        return database;
    }

    public AuthenticationService authentication() {
        return authenticationService;
    }

    public CaseService cases() {
        return caseService;
    }

    public CustodyService custody() {
        return custodyService;
    }

    public DeliveryService deliveries() {
        return deliveryService;
    }

    public ReportingService reporting() {
        return reportingService;
    }

    public CaseEventPublisher events() {
        return eventPublisher;
    }

    public SessionManager sessions() {
        return sessionManager;
    }

    public PasswordHasher passwordHasher() {
        return passwordHasher;
    }

    public DashboardNotificationChannel dashboardAlerts() {
        return dashboardAlerts;
    }

    public UserRepository users() {
        return userRepository;
    }

    public StorageLocationRepository locations() {
        return locationRepository;
    }

    @Override
    public void close() {
        subscriptions.forEach(CaseEventPublisher.Subscription::close);
        subscriptions.clear();
        database.close();
        LOG.info("Application context closed");
    }
}
