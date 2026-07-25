package rw.mku.baggage.concurrency;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import rw.mku.baggage.application.ApplicationContext;
import rw.mku.baggage.application.command.RecordScanCommand;
import rw.mku.baggage.application.command.RegisterCaseCommand;
import rw.mku.baggage.application.command.TransferCustodyCommand;
import rw.mku.baggage.application.dto.CaseDetail;
import rw.mku.baggage.application.security.Session;
import rw.mku.baggage.domain.MishandlingType;
import rw.mku.baggage.domain.Role;
import rw.mku.baggage.domain.ScanType;
import rw.mku.baggage.domain.exception.CustodyConflictException;
import rw.mku.baggage.domain.model.BaggageCase;
import rw.mku.baggage.domain.model.PasswordHash;
import rw.mku.baggage.domain.model.User;
import rw.mku.baggage.infrastructure.config.AppConfig;

import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("Concurrency & Atomicity Barrier Tests: Single Current Custodian Rule")
class CustodyConcurrencyBarrierTest {

    private ApplicationContext context;
    private Session session1;
    private Session session2;
    private PasswordHash defaultHash;

    @BeforeEach
    void setUp() throws Exception {
        AppConfig config = AppConfig.load();
        context = ApplicationContext.bootstrap(config);
        Instant now = Instant.now();
        defaultHash = new PasswordHash("pbkdf2-sha256$210000$c2FsdA==$aGFzaA==");

        User admin = context.database().readOnly(c -> context.users().findByUsername("administrator"))
                .orElseGet(() -> context.database().inTransaction(c -> context.users().save(
                        new User(null, "administrator", "System Administrator", Role.ADMINISTRATOR, defaultHash, true, now, now))));

        session1 = new Session("token-1", admin, "device-1", now, now, now.plusSeconds(3600), now.plusSeconds(28800));
        session2 = new Session("token-2", admin, "device-2", now, now, now.plusSeconds(3600), now.plusSeconds(28800));
    }

    @AfterEach
    void tearDown() throws Exception {
        if (context != null) {
            context.close();
        }
    }

    @Test
    @DisplayName("Barrier test: Two concurrent transfer requests on the same case — exactly ONE succeeds and ONE fails")
    void testConcurrentCustodyTransferBarrier() throws Exception {
        Instant t0 = Instant.now();
        long seed = System.currentTimeMillis();

        User handler1 = context.database().readOnly(c -> context.users().findByUsername("j.habimana"))
                .orElseGet(() -> context.database().inTransaction(c -> context.users().save(
                        new User(null, "j.habimana", "Jean Bosco Habimana", Role.BAGGAGE_HANDLER, defaultHash, true, t0, t0))));

        User handler2 = context.database().readOnly(c -> context.users().findByUsername("a.rwema"))
                .orElseGet(() -> context.database().inTransaction(c -> context.users().save(
                        new User(null, "a.rwema", "Alphonse Rwema", Role.BAGGAGE_HANDLER, defaultHash, true, t0, t0))));

        long h1Id = handler1.id();
        long h2Id = handler2.id();

        String uniqueTag = "073" + String.format("%07d", (int)(Math.random() * 10000000));

        RegisterCaseCommand regCmd = RegisterCaseCommand.builder()
                .bagTag(uniqueTag)
                .passengerName("David Mutesa")
                .recordLocator("RW9911")
                .email("david@example.com")
                .phone("+250788998877")
                .deliveryAddress("Kigali")
                .documentSuffix("310")
                .carrierCode("WB")
                .flightNumber("102")
                .originAirport("KGL")
                .destinationAirport("EBB")
                .scheduledArrival(t0)
                .mishandlingType(MishandlingType.MISSING)
                .description("Black Samsonite bag")
                .build();

        BaggageCase registered = context.cases().register(session1, regCmd);
        String ref = registered.reference().value();

        // 1. MATCH scan to locate case (status: REPORTED -> LOCATED)
        Instant t1 = t0.plusSeconds(5);
        context.custody().recordScan(session1, new RecordScanCommand(
                uniqueTag, ScanType.MATCH, "T1-STORE-A1", "device-1", h1Id, t1, "req-scan-" + seed));

        // 2. Initial custody transfer to handler 1 (status: LOCATED -> IN_CUSTODY)
        Instant t2 = t1.plusSeconds(5);
        TransferCustodyCommand initCmd = new TransferCustodyCommand(
                ref, h1Id, null, "T1-STORE-A1", "device-1", "ACK-INIT", "Initial receipt", t2, "req-init-" + seed);
        context.custody().transferCustody(session1, initCmd);

        CyclicBarrier barrier = new CyclicBarrier(2);
        CountDownLatch doneLatch = new CountDownLatch(2);

        AtomicInteger successCount = new AtomicInteger();
        AtomicInteger failureCount = new AtomicInteger();

        ExecutorService executor = Executors.newFixedThreadPool(2);

        Instant t3 = t2.plusSeconds(5);

        // Thread 1 attempts to transfer custody to handler 2 from handler 1
        executor.submit(() -> {
            try {
                barrier.await(); // Synchronize start
                TransferCustodyCommand cmd1 = new TransferCustodyCommand(
                        ref, h2Id, h1Id, "T1-STORE-A2", "device-1", "ACK-1", "Transfer 1", t3, "req-conc-1-" + seed);
                context.custody().transferCustody(session1, cmd1);
                successCount.incrementAndGet();
            } catch (CustodyConflictException e) {
                failureCount.incrementAndGet();
            } catch (Exception e) {
                failureCount.incrementAndGet();
            } finally {
                doneLatch.countDown();
            }
        });

        // Thread 2 attempts to transfer custody to handler 2 simultaneously from handler 1
        executor.submit(() -> {
            try {
                barrier.await(); // Synchronize start
                TransferCustodyCommand cmd2 = new TransferCustodyCommand(
                        ref, h2Id, h1Id, "T2-STORE-B1", "device-2", "ACK-2", "Transfer 2", t3, "req-conc-2-" + seed);
                context.custody().transferCustody(session2, cmd2);
                successCount.incrementAndGet();
            } catch (CustodyConflictException e) {
                failureCount.incrementAndGet();
            } catch (Exception e) {
                failureCount.incrementAndGet();
            } finally {
                doneLatch.countDown();
            }
        });

        assertTrue(doneLatch.await(10, TimeUnit.SECONDS), "Concurrent operations did not finish in time");
        executor.shutdown();

        // Exactly one thread succeeded and one thread failed safely
        assertEquals(1, successCount.get(), "Exactly one concurrent transfer must succeed");
        assertEquals(1, failureCount.get(), "Exactly one concurrent transfer must fail with custody conflict");

        // Verify final database state: case has one single valid current custodian
        CaseDetail detail = context.cases().detail(session1, ref);
        assertNotNull(detail.baggageCase().custodian().orElse(null), "Case must have one current custodian");
        assertEquals(h2Id, detail.baggageCase().custodian().get(), "Current custodian must be updated to handler 2");
    }
}
