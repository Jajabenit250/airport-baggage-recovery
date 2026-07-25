package rw.mku.baggage.application;

import rw.mku.baggage.application.command.RecordScanCommand;
import rw.mku.baggage.application.command.RegisterCaseCommand;
import rw.mku.baggage.application.command.ReleaseCaseCommand;
import rw.mku.baggage.application.command.TransferCustodyCommand;
import rw.mku.baggage.application.security.Session;
import rw.mku.baggage.domain.MishandlingType;
import rw.mku.baggage.domain.Priority;
import rw.mku.baggage.domain.Role;
import rw.mku.baggage.domain.ScanType;
import rw.mku.baggage.domain.model.BaggageCase;
import rw.mku.baggage.domain.model.User;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.logging.Logger;

/**
 * Loads demonstration accounts and representative cases on a fresh database.
 *
 * <p>Runs only when {@code app_user} is empty, so restarting the system never duplicates or
 * resets data. Cases are created through the real services rather than by direct inserts: that
 * way the seed data satisfies every invariant, produces genuine audit rows and a genuine chain of
 * custody, and doubles as a smoke test of the whole write path on first launch.</p>
 *
 * <p>Demonstration passwords come from configuration, not from this file, and a warning is logged
 * when the built-in default is used. Seeding is meant to be switched off in any real deployment
 * via {@code demo.seed.enabled=false}.</p>
 */
public final class DemoDataSeeder {

    private static final Logger LOG = Logger.getLogger(DemoDataSeeder.class.getName());

    private static final String DEFAULT_DEMO_PASSWORD = "Baggage#2026";

    private final ApplicationContext context;

    public DemoDataSeeder(ApplicationContext context) {
        this.context = context;
    }

    /** Seeds accounts and cases when the database has no users yet. */
    public void seedIfEmpty() {
        long existing = context.database().readOnly(c -> context.users().count());
        if (existing > 0) {
            LOG.fine(() -> "Demo seed skipped: " + existing + " accounts already exist");
            return;
        }

        String password = context.config().get("demo.password", DEFAULT_DEMO_PASSWORD);
        if (DEFAULT_DEMO_PASSWORD.equals(password)) {
            LOG.warning("Seeding demonstration accounts with the built-in default password. "
                    + "Set demo.password, or demo.seed.enabled=false, before any real use.");
        }

        User administrator = createFirstAdministrator(password);
        Session adminSession = context.sessions().open(administrator, "demo-seeder", Instant.now());

        List<Account> accounts = List.of(
                new Account("c.uwase", "Claudine Uwase", Role.SUPERVISOR),
                new Account("y.nshimiyimana", "Nshimiyimana Yves", Role.SUPERVISOR),
                new Account("j.kessy", "Jordy Kessy", Role.SUPERVISOR),
                new Account("e.nkurunziza", "Eric Nkurunziza", Role.PASSENGER_SERVICE_AGENT),
                new Account("d.mukamana", "Diane Mukamana", Role.PASSENGER_SERVICE_AGENT),
                new Account("j.habimana", "Jean Bosco Habimana", Role.BAGGAGE_HANDLER),
                new Account("a.rwema", "Alphonse Rwema", Role.BAGGAGE_HANDLER),
                // The district in a courier's name drives the demo distance estimate.
                new Account("p.nsengimana", "Patrick Nsengimana Kicukiro", Role.COURIER),
                new Account("s.ingabire", "Solange Ingabire Gasabo", Role.COURIER));

        for (Account account : accounts) {
            context.authentication().createUser(adminSession, account.username(),
                    account.fullName(), account.role(), password.toCharArray());
        }
        LOG.info(() -> "Created %d demonstration accounts".formatted(accounts.size() + 1));

        seedCases();
        context.authentication().logout(adminSession.token());
    }

    /**
     * Creates the first administrator directly.
     *
     * <p>{@link AuthenticationService#createUser} requires an existing session holding
     * {@code USER_MANAGE}, and on an empty database there is nobody to hold it. Bootstrapping the
     * very first account is the one legitimate exception to that rule, and confining it to this
     * method keeps the rule intact everywhere else.</p>
     */
    private User createFirstAdministrator(String password) {
        User draft = User.newAccount("admin", "System Administrator", Role.ADMINISTRATOR,
                context.passwordHasher().hash(password.toCharArray()));
        return context.database().inTransaction(c -> context.users().save(draft));
    }

    private void seedCases() {
        Session agent = sessionFor("e.nkurunziza");
        Session agent2 = sessionFor("d.mukamana");
        Session handler = sessionFor("j.habimana");
        Session handler2 = sessionFor("a.rwema");
        long handlerId = handler.userId();
        long handler2Id = handler2.userId();

        Instant now = Instant.now();

        // 1. A fresh report, still untouched.
        BaggageCase reported = context.cases().register(agent, RegisterCaseCommand.builder()
                .bagTag("0731402118")
                .passengerName("Alice Mukamana")
                .recordLocator("RW7K2M")
                .email("alice.mukamana@example.com")
                .phone("+250788112233")
                .deliveryAddress("14 KG 7 Ave, Kimihurura, Gasabo")
                .documentSuffix("41K")
                .carrierCode("RW").flightNumber("412")
                .originAirport("KGL").destinationAirport("DXB")
                .scheduledArrival(now.minus(Duration.ofHours(3)))
                .connectionDeparture(now.plus(Duration.ofHours(2)))
                .mishandlingType(MishandlingType.MISSING)
                .description("Black hard-shell 24 inch spinner, red ribbon on the handle")
                .build());
        backdate(reported, Duration.ofHours(4));

        // 2. Actively searched, deliberately old so it shows as overdue in the dashboard.
        BaggageCase searching = context.cases().register(agent2, RegisterCaseCommand.builder()
                .bagTag("0571998043")
                .passengerName("Bernard Okello")
                .recordLocator("QT44XZ")
                .email("b.okello@example.com")
                .phone("+256701445566")
                .documentSuffix("772")
                .carrierCode("KQ").flightNumber("478")
                .originAirport("NBO").destinationAirport("KGL")
                .scheduledArrival(now.minus(Duration.ofHours(52)))
                .mishandlingType(MishandlingType.MISROUTED)
                .description("Olive green soft duffel bag with a broken side zip")
                .requestedPriority(Priority.HIGH)
                .build());
        backdate(searching, Duration.ofHours(52));
        context.cases().beginSearch(agent2, searching.reference().value());

        // 3. Located by a ramp scan, then signed for by a handler: full custody chain.
        BaggageCase inCustody = context.cases().register(agent, RegisterCaseCommand.builder()
                .bagTag("0839110477")
                .passengerName("Chantal Ndayisaba")
                .recordLocator("ZP19QQ")
                .email("chantal.n@example.com")
                .phone("+250722334455")
                .deliveryAddress("22 KK 15 Rd, Niboye, Kicukiro")
                .documentSuffix("903")
                .carrierCode("ET").flightNumber("806")
                .originAirport("ADD").destinationAirport("KGL")
                .scheduledArrival(now.minus(Duration.ofHours(20)))
                .mishandlingType(MishandlingType.MISSING)
                .description("Navy blue cabin trolley with an airline priority tag")
                .build());
        backdate(inCustody, Duration.ofHours(20));
        context.cases().beginSearch(agent, inCustody.reference().value());
        context.custody().recordScan(handler, new RecordScanCommand("0839110477", ScanType.MATCH,
                "SORT-HALL", "SCAN-T1-04", handlerId, now.minus(Duration.ofHours(6)),
                "seed-scan-match-0001"));
        context.custody().transferCustody(handler, TransferCustodyCommand.firstAcceptance(
                inCustody.reference().value(), handlerId, "T1-STORE-A1", "SCAN-T1-04",
                "HANDLER-SIGN-01", "Bag intact, tag legible",
                now.minus(Duration.ofHours(6)), "seed-custody-0001"));
        context.custody().recordScan(handler, new RecordScanCommand("0839110477", ScanType.STORE,
                "T1-STORE-A1", "SCAN-T1-04", handlerId, now.minus(Duration.ofHours(6)),
                "seed-scan-store-0001"));

        // 4. Ready for release, with a second custody link to a different handler.
        BaggageCase ready = context.cases().register(agent, RegisterCaseCommand.builder()
                .bagTag("0125770319")
                .passengerName("Daniel Byiringiro")
                .recordLocator("MM82LK")
                .email("d.byiringiro@example.com")
                .phone("+250733556677")
                .documentSuffix("158")
                .carrierCode("RW").flightNumber("209")
                .originAirport("JNB").destinationAirport("KGL")
                .scheduledArrival(now.minus(Duration.ofHours(30)))
                .mishandlingType(MishandlingType.MISSING)
                .description("Grey Samsonite 28 inch with a cracked left wheel")
                .build());
        backdate(ready, Duration.ofHours(30));
        context.cases().beginSearch(agent, ready.reference().value());
        context.custody().recordScan(handler, new RecordScanCommand("0125770319", ScanType.MATCH,
                "T1-BELT-03", "SCAN-T1-02", handlerId, now.minus(Duration.ofHours(9)),
                "seed-scan-match-0002"));
        context.custody().transferCustody(handler, TransferCustodyCommand.firstAcceptance(
                ready.reference().value(), handlerId, "T1-STORE-A2", "SCAN-T1-02",
                "HANDLER-SIGN-02", null, now.minus(Duration.ofHours(9)), "seed-custody-0002"));
        // A genuine handover: the second handler states that the first one currently holds it.
        context.custody().transferCustody(handler2, new TransferCustodyCommand(
                ready.reference().value(), handler2Id, handlerId, "T1-DESK-01", "SCAN-T1-01",
                "HANDLER-SIGN-03", "Moved to the desk for collection",
                now.minus(Duration.ofHours(2)), "seed-custody-0003"));
        context.custody().markReadyForRelease(handler2, ready.reference().value());

        // 5. A completed recovery, so reports have a non-empty average recovery time.
        BaggageCase releasedCase = context.cases().register(agent2, RegisterCaseCommand.builder()
                .bagTag("0662004891")
                .passengerName("Esther Nyirahabimana")
                .recordLocator("HH31VB")
                .email("esther.n@example.com")
                .phone("+250788998877")
                .documentSuffix("620")
                .carrierCode("QR").flightNumber("1373")
                .originAirport("DOH").destinationAirport("KGL")
                .scheduledArrival(now.minus(Duration.ofHours(40)))
                .mishandlingType(MishandlingType.MISSING)
                .description("Red canvas backpack with a laptop sleeve")
                .build());
        backdate(releasedCase, Duration.ofHours(38));
        context.cases().beginSearch(agent2, releasedCase.reference().value());
        context.custody().recordScan(handler, new RecordScanCommand("0662004891", ScanType.MATCH,
                "T2-BELT-07", "SCAN-T2-01", handlerId, now.minus(Duration.ofHours(26)),
                "seed-scan-match-0003"));
        context.custody().transferCustody(handler, TransferCustodyCommand.firstAcceptance(
                releasedCase.reference().value(), handlerId, "T2-STORE-B1", "SCAN-T2-01",
                "HANDLER-SIGN-04", null, now.minus(Duration.ofHours(26)), "seed-custody-0004"));
        context.custody().markReadyForRelease(handler, releasedCase.reference().value());
        context.custody().release(agent2, ReleaseCaseCommand.standard(
                releasedCase.reference().value(), "620", "004891", true, "seed-release-0001"));

        // 6. A damaged bag with evidence: exercises the mandatory-evidence rule.
        BaggageCase damaged = context.cases().register(agent, RegisterCaseCommand.builder()
                .bagTag("0940337265")
                .passengerName("Fabrice Kagabo")
                .recordLocator("WD57PN")
                .email("f.kagabo@example.com")
                .phone("+250789223344")
                .documentSuffix("305")
                .carrierCode("SA").flightNumber("178")
                .originAirport("CPT").destinationAirport("KGL")
                .scheduledArrival(now.minus(Duration.ofHours(8)))
                .mishandlingType(MishandlingType.DAMAGED)
                .description("Silver aluminium case, lid deformed on arrival")
                .damageNotes("Lid corner crushed and latch bent; contents appear undisturbed. "
                        + "Photographed at the desk in the passenger's presence.")
                // SHA-256 digests of the two photographs held in the evidence store.
                .photoHashes(List.of(
                        "daa1496f829149ffb52104c8584e7a06db728a7ca10dc093cdbd827245323699",
                        "c7028f46ed5e18861ba3dbbbab6b450372c05c53c2594ab8066e0eef07b28c25"))
                .build());
        backdate(damaged, Duration.ofHours(8));

        // 7. A pilferage report, which the standard policy starts at HIGH priority.
        BaggageCase pilfered = context.cases().register(agent2, RegisterCaseCommand.builder()
                .bagTag("0448261730")
                .passengerName("Grace Uwimana")
                .recordLocator("BN66TR")
                .phone("+250781667788")
                .documentSuffix("447")
                .carrierCode("RW").flightNumber("305")
                .originAirport("BJM").destinationAirport("KGL")
                .scheduledArrival(now.minus(Duration.ofHours(14)))
                .mishandlingType(MishandlingType.PILFERED)
                .description("Brown leather holdall, arrived with the zip pull removed")
                .damageNotes("Zip pull missing and one strap cut. Passenger reports a camera "
                        + "and charger missing. Airport security notified at the desk.")
                .build());
        backdate(pilfered, Duration.ofHours(14));

        // An unmatched scan: a tag read for a bag nobody has reported yet.
        context.custody().recordScan(handler2, new RecordScanCommand("0733555001",
                ScanType.SIGHTING, "SORT-HALL", "SCAN-T1-09", handler2Id,
                now.minus(Duration.ofMinutes(35)), "seed-scan-orphan-0001"));

        context.authentication().logout(agent.token());
        context.authentication().logout(agent2.token());
        context.authentication().logout(handler.token());
        context.authentication().logout(handler2.token());

        LOG.info("Demonstration cases seeded: 7 cases with scans, custody chain and one release");
    }

    /**
     * Moves a seeded case's report time into the past.
     *
     * <p>Demonstration only, and the one place the seeder bypasses a service. Report time is set
     * by the clock at registration by design — an agent cannot backdate a case — so the ageing,
     * overdue and average-recovery figures can only be made realistic by adjusting the row
     * directly here.</p>
     */
    private void backdate(BaggageCase baggageCase, Duration age) {
        context.database().runInTransaction(connection -> {
            try (var statement = connection.prepareStatement(
                    "UPDATE baggage_case SET reported_at = ? WHERE reference = ?")) {
                statement.setObject(1, java.time.OffsetDateTime.ofInstant(
                        Instant.now().minus(age), java.time.ZoneOffset.UTC));
                statement.setString(2, baggageCase.reference().value());
                statement.executeUpdate();
            }
        });
    }

    private Session sessionFor(String username) {
        User user = context.database().readOnly(c -> context.users().findByUsername(username))
                .orElseThrow(() -> new IllegalStateException("Seeded account missing: " + username));
        return context.sessions().open(user, "demo-seeder", Instant.now());
    }

    /** Convenience carrier for the account table above. */
    private record Account(String username, String fullName, Role role) {

        Account {
            username = username.toLowerCase(Locale.ROOT);
        }
    }
}
