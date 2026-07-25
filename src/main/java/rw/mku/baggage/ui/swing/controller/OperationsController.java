package rw.mku.baggage.ui.swing.controller;

import rw.mku.baggage.application.ApplicationContext;
import rw.mku.baggage.application.command.RegisterCaseCommand;
import rw.mku.baggage.application.command.ReleaseCaseCommand;
import rw.mku.baggage.application.command.TransferCustodyCommand;
import rw.mku.baggage.application.dto.CaseDetail;
import rw.mku.baggage.application.dto.RecoveryStatistics;
import rw.mku.baggage.application.security.Session;
import rw.mku.baggage.domain.Permission;
import rw.mku.baggage.domain.Priority;
import rw.mku.baggage.domain.model.BaggageCase;
import rw.mku.baggage.domain.model.CustodyTransfer;
import rw.mku.baggage.domain.model.ReleaseRecord;
import rw.mku.baggage.domain.model.StorageLocation;
import rw.mku.baggage.domain.repository.CaseQuery;
import rw.mku.baggage.infrastructure.logging.CorrelationId;
import rw.mku.baggage.ui.swing.BackgroundTask;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.function.Consumer;

/**
 * The C in the desktop's MVC: the only place the views reach the application services.
 *
 * <p>Two rules hold here and nowhere else in the UI package. First, every service call is wrapped
 * in a {@link BackgroundTask}, so no view can accidentally block the event dispatch thread —
 * views are handed callbacks, never futures they might be tempted to wait on. Second, every call
 * runs inside a fresh {@link CorrelationId}, so a user action in this client can be traced
 * through the service layer, the audit trail and the log file with one identifier.</p>
 *
 * <p>The controller holds the session and answers permission questions on the views' behalf, so a
 * view never inspects a role to decide whether to show a button.</p>
 */
public final class OperationsController {

    private final ApplicationContext context;
    private final Session session;

    public OperationsController(ApplicationContext context, Session session) {
        this.context = context;
        this.session = session;
    }

    public Session session() {
        return session;
    }

    public boolean can(Permission permission) {
        return session.can(permission);
    }

    // ---------------------------------------------------------------- cases

    public void loadCases(CaseQuery query, Consumer<List<BaggageCase>> onLoaded,
                          Consumer<Throwable> onError) {
        run(() -> context.cases().search(session, query), onLoaded, onError);
    }

    public void loadDetail(String reference, Consumer<CaseDetail> onLoaded,
                           Consumer<Throwable> onError) {
        run(() -> context.cases().detail(session, reference), onLoaded, onError);
    }

    public void registerCase(RegisterCaseCommand command, Consumer<BaggageCase> onRegistered,
                             Consumer<Throwable> onError) {
        run(() -> context.cases().register(session, command), onRegistered, onError);
    }

    public void beginSearch(String reference, Consumer<BaggageCase> onDone,
                            Consumer<Throwable> onError) {
        run(() -> context.cases().beginSearch(session, reference), onDone, onError);
    }

    public void changePriority(String reference, Priority priority,
                               Consumer<BaggageCase> onDone, Consumer<Throwable> onError) {
        run(() -> context.cases().changePriority(session, reference, priority), onDone, onError);
    }

    public void closeCase(String reference, String reason, Consumer<BaggageCase> onDone,
                          Consumer<Throwable> onError) {
        run(() -> context.cases().close(session, reference, reason), onDone, onError);
    }

    // ---------------------------------------------------------------- custody

    /**
     * Accepts custody for the signed-in user.
     *
     * @param expectedHolder who the screen believes holds the bag; the service refuses the
     *                       transfer if that is already out of date, which is how two desks
     *                       reaching for the same bag are resolved
     */
    public void acceptCustody(String reference, Long expectedHolder, String locationCode,
                              String acknowledgement, String note,
                              Consumer<CustodyTransfer> onDone, Consumer<Throwable> onError) {
        run(() -> context.custody().transferCustody(session, new TransferCustodyCommand(
                reference, session.userId(), expectedHolder, locationCode,
                "swing-desktop", acknowledgement, note, Instant.now(), newRequestId("xfer"))),
                onDone, onError);
    }

    public void markReadyForRelease(String reference, Consumer<BaggageCase> onDone,
                                    Consumer<Throwable> onError) {
        run(() -> context.custody().markReadyForRelease(session, reference), onDone, onError);
    }

    public void release(String reference, String document, String tagStub, boolean identityConfirmed,
                        Long supervisorId, String supervisorName, String supervisorReason,
                        Consumer<ReleaseRecord> onDone, Consumer<Throwable> onError) {
        run(() -> context.custody().release(session, new ReleaseCaseCommand(
                reference, document, tagStub, identityConfirmed,
                supervisorId, supervisorName, supervisorReason,
                supervisorId == null ? null : Instant.now(), newRequestId("rel"))),
                onDone, onError);
    }

    public void returnToCustody(String reference, String reason, Consumer<BaggageCase> onDone,
                                Consumer<Throwable> onError) {
        run(() -> context.custody().returnToCustody(session, reference, reason), onDone, onError);
    }

    // ---------------------------------------------------------------- reference data

    public void loadLocations(Consumer<List<StorageLocation>> onLoaded, Consumer<Throwable> onError) {
        run(() -> context.cases().listLocations(), onLoaded, onError);
    }

    public void loadSupervisors(Consumer<List<rw.mku.baggage.domain.model.User>> onLoaded,
                                Consumer<Throwable> onError) {
        run(() -> context.authentication().listByRole(rw.mku.baggage.domain.Role.SUPERVISOR),
                onLoaded, onError);
    }

    // ---------------------------------------------------------------- reporting

    public void loadStatistics(Instant from, Instant to, Consumer<RecoveryStatistics> onLoaded,
                               Consumer<Throwable> onError) {
        run(() -> context.reporting().statistics(session, from, to), onLoaded, onError);
    }

    public void loadOverdue(Consumer<List<BaggageCase>> onLoaded, Consumer<Throwable> onError) {
        run(() -> context.reporting().overdueSearches(session), onLoaded, onError);
    }

    public void loadWorkload(Consumer<List<BaggageCase>> onLoaded, Consumer<Throwable> onError) {
        run(() -> context.reporting().openWorkload(session), onLoaded, onError);
    }

    public void loadCustodyExceptions(
            Consumer<List<rw.mku.baggage.application.ReportingService.CustodyException>> onLoaded,
            Consumer<Throwable> onError) {
        run(() -> context.reporting().custodyExceptions(session), onLoaded, onError);
    }

    /** Renders and writes a case export, returning the file it landed in. */
    public void exportCases(Instant from, Instant to, Consumer<Path> onWritten,
                            Consumer<Throwable> onError) {
        run(() -> {
            String csv = context.reporting().exportCasesCsv(session, from, to);
            return context.reporting().writeCsv(session, csv, "cases");
        }, onWritten, onError);
    }

    public void exportCustodyChain(String reference, Consumer<Path> onWritten,
                                   Consumer<Throwable> onError) {
        run(() -> {
            String csv = context.reporting().exportCustodyChainCsv(session, reference);
            return context.reporting().writeCsv(session, csv,
                    "custody-" + reference.replace("-", ""));
        }, onWritten, onError);
    }

    // ---------------------------------------------------------------- plumbing

    /** Every service call goes through here: off the EDT, and inside a correlation scope. */
    private <T> void run(java.util.function.Supplier<T> work, Consumer<T> onSuccess,
                         Consumer<Throwable> onError) {
        String correlationId = CorrelationId.generate();
        BackgroundTask.of(() -> CorrelationId.call(correlationId, work))
                .onSuccess(onSuccess)
                .onFailure(onError)
                .execute();
    }

    private String newRequestId(String prefix) {
        return "%s-desktop-%s-%d".formatted(prefix, session.username(), System.nanoTime());
    }

    public ApplicationContext context() {
        return context;
    }
}
