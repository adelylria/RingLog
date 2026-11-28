package com.adelylria.ringlog.ui;

import java.awt.Component;
import java.awt.Container;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import javax.swing.JButton;
import javax.swing.JMenuItem;
import javax.swing.SwingUtilities;

import com.adelylria.ringlog.diagnostics.RingLogLogging;
import com.adelylria.ringlog.model.EventType;
import com.adelylria.ringlog.model.view.BirdEventDetail;
import com.adelylria.ringlog.model.view.BirdEventReportRow;
import com.adelylria.ringlog.model.view.BirdEventTimelineItem;
import com.adelylria.ringlog.report.RecordReportFormat;
import com.adelylria.ringlog.report.RecordReportResult;
import com.adelylria.ringlog.report.RecordReportSelection;
import com.adelylria.ringlog.repository.BirdEventRepository;
import com.adelylria.ringlog.storage.AppPaths;
import com.adelylria.ringlog.ui.panels.CaptureListPanel;

/** Runs the actual report worker without native dialogs or user data. */
public final class CaptureReportExportUiTest {
    private static final RecordReportSelection SELECTION = new RecordReportSelection(
            List.of(1L), List.of("Filtro privado que no debe registrarse"));

    private CaptureReportExportUiTest() { }

    public static void reportWorkerRejectsDuplicatesRecoversAndLogsSafely() throws Exception {
        Path root = Files.createTempDirectory("ringlog-report-ui-");
        try {
            var logging = RingLogLogging.initialize(AppPaths.forDataRoot(root.resolve("appdata")));
            require(logging.persistent(), "Lifecycle logs must be verifiable in an isolated directory");
            MemoryRepository repository = new MemoryRepository();
            TestPanel panel = edt(() -> new TestPanel(repository));
            edt(() -> { panel.refresh(); return null; });
            await(() -> Boolean.FALSE.equals(panel.getClientProperty("RingLog.filterPending")), "Timeline must load");

            for (RecordReportFormat format : RecordReportFormat.values()) {
                Path destination = root.resolve("destino-privado-" + format.name());
                Gate gate = new Gate();
                repository.gate = gate;
                int readsBefore = repository.reportReads.get();
                int successBefore = panel.completed.get();
                edt(() -> { startWorker(panel, format, destination); return null; });
                require(gate.entered.await(5, TimeUnit.SECONDS), "A report read must start outside the EDT");
                try {
                    edt(() -> {
                        JButton export = find(panel, "exportRecords", JButton.class);
                        require(!export.isEnabled(), "The actual worker must disable its export button");
                        // A retained context menu can still invoke its items while the owner button is disabled.
                        for (Component component : export.getComponentPopupMenu().getComponents()) {
                            if (component instanceof JMenuItem item) item.doClick();
                        }
                        startWorker(panel, format, root.resolve("segundo-destino-privado"));
                        require(panel.repeatedRequests.get() == 0,
                                "Busy menu requests must not launch a second chooser or export callback");
                        return null;
                    });
                    require(repository.reportReads.get() == readsBefore + 1,
                            "A repeated worker call must not start another database read");
                } finally { gate.release.countDown(); }
                await(() -> panel.completed.get() == successBefore + 1, "The first report must complete");
                require(Files.isRegularFile(format.pathFor(destination)), "The requested format must be written");
                edt(() -> {
                    require(find(panel, "exportRecords", JButton.class).isEnabled(),
                            "A successful report must restore export availability");
                    return null;
                });

                int errorsBefore = panel.failed.get();
                repository.failure = new IllegalStateException("mensaje privado de destino",
                        new AccessDeniedException("archivo-privado-no-registrar"));
                edt(() -> { startWorker(panel, format, root.resolve("fallo-privado")); return null; });
                await(() -> panel.failed.get() == errorsBefore + 1, "A failed read must reach the error feedback");
                edt(() -> {
                    require(find(panel, "exportRecords", JButton.class).isEnabled(),
                            "A failed report must release the guard and restore export availability");
                    return null;
                });
                repository.failure = null;
                edt(() -> { startWorker(panel, format, root.resolve("reintento-privado-" + format.name())); return null; });
                await(() -> panel.completed.get() == successBefore + 2, "Export must work again after a failure");
                repository.failure = new IllegalStateException("mensaje privado de memoria",
                        new OutOfMemoryError("detalle de memoria no registrar"));
                edt(() -> { startWorker(panel, format, root.resolve("memoria-privada")); return null; });
                await(() -> panel.failed.get() == errorsBefore + 2, "A wrapped memory error must reach failure feedback");
                edt(() -> {
                    require(panel.lastError.get().contains("memoria") && panel.lastError.get().contains("filtros")
                                    && panel.lastError.get().contains("Reduce")
                                    && find(panel, "exportRecords", JButton.class).isEnabled(),
                            "A memory failure must give a Spanish recovery action and release the export guard");
                    return null;
                });
                repository.failure = null;
            }
            RingLogLogging.shutdown();
            String log = Files.readString(logging.logFile(), StandardCharsets.UTF_8);
            for (RecordReportFormat format : RecordReportFormat.values()) {
                String operation = "record_export_" + format.name().toLowerCase(java.util.Locale.ROOT);
                require(count(log, "operation_start name=" + operation) == 4,
                        "Each real attempt must log one start; rejected duplicates must not log another attempt");
                require(count(log, "operation_complete name=" + operation) == 2
                                && count(log, "operation_failure name=" + operation + " reason=AccessDeniedException") == 1
                                && count(log, "operation_failure name=" + operation + " reason=OutOfMemoryError") == 1,
                        "Completion must include the format, and failure must identify its safe root cause class");
            }
            require(log.contains("durationMs=") && log.contains("count=1"),
                    "Completion logs must expose duration and exported record count");
            for (String secret : List.of("destino-privado", "archivo-privado", "RING-PRIVATE",
                    "Species PRIVATE", "Filtro privado", "nota-privada", "mensaje privado")) {
                require(!log.contains(secret), "Lifecycle logging must not expose destinations, filters or record data");
            }
        } finally {
            RingLogLogging.shutdown();
            try (var paths = Files.walk(root)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
            }
        }
    }

    private static void startWorker(CaptureListPanel panel, RecordReportFormat format, Path destination) {
        try {
            Method method = CaptureListPanel.class.getDeclaredMethod("exportInBackground",
                    RecordReportFormat.class, RecordReportSelection.class, Path.class);
            method.setAccessible(true);
            method.invoke(panel, format, SELECTION, destination);
        } catch (ReflectiveOperationException exception) { throw new AssertionError(exception); }
    }

    private static final class TestPanel extends CaptureListPanel {
        final AtomicInteger completed = new AtomicInteger(), failed = new AtomicInteger();
        final AtomicReference<String> lastError = new AtomicReference<>();
        final AtomicInteger repeatedRequests;
        TestPanel(MemoryRepository repository) {
            this(repository, new AtomicInteger());
        }
        private TestPanel(MemoryRepository repository, AtomicInteger repeatedRequests) {
            super(repository, ignored -> { }, () -> { }, (format, selection) -> repeatedRequests.incrementAndGet());
            this.repeatedRequests = repeatedRequests;
        }
        @Override protected void showReportResult(RecordReportResult result) {
            require(SwingUtilities.isEventDispatchThread(), "Completion feedback must run on the EDT");
            completed.incrementAndGet();
        }
        @Override protected void showExportError(String message) {
            require(SwingUtilities.isEventDispatchThread(), "Failure feedback must run on the EDT");
            lastError.set(message);
            failed.incrementAndGet();
        }
    }

    private static final class MemoryRepository extends BirdEventRepository {
        final AtomicInteger reportReads = new AtomicInteger();
        volatile Gate gate;
        volatile RuntimeException failure;
        @Override public List<BirdEventTimelineItem> findTimeline() {
            return List.of(new BirdEventTimelineItem(1, 1, "RING-PRIVATE", EventType.RINGING,
                    "2026-01-01", "12:00", "Species PRIVATE", "Lugar", "nota-privada", "GOOD", null));
        }
        @Override public List<BirdEventReportRow> findReportRows(List<Long> ids) {
            require(!SwingUtilities.isEventDispatchThread(), "Report reads must not block the EDT");
            reportReads.incrementAndGet();
            Gate waiting = gate;
            if (waiting != null) {
                gate = null;
                waiting.entered.countDown();
                try { require(waiting.release.await(5, TimeUnit.SECONDS), "Blocked read must eventually be released"); }
                catch (InterruptedException exception) { Thread.currentThread().interrupt(); throw new IllegalStateException(exception); }
            }
            if (failure != null) throw failure;
            BirdEventDetail detail = new BirdEventDetail(
                    1, 1, "RING-PRIVATE", "Species PRIVATE", EventType.RINGING,
                    "2026-01-01", "12:00", "Lugar", null, null, null,
                    "M", null, null, null, null, "CORRECT", null, null, null, "GOOD", null,
                    null, null, null, null, "0%", "Nula", "Templado", "Nulo",
                    null, null, "nota-privada", false, null, null, List.of());
            return List.of(BirdEventReportRow.fromDetail(detail));
        }
    }

    private static final class Gate { final CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1); }
    private static int count(String text, String needle) {
        int matches = 0;
        for (int index = 0; (index = text.indexOf(needle, index)) >= 0; index += needle.length()) matches++;
        return matches;
    }
    private static <T extends Component> T find(Component root, String name, Class<T> type) {
        if (type.isInstance(root) && name.equals(root.getName())) return type.cast(root);
        if (root instanceof Container parent) for (Component child : parent.getComponents()) {
            T result = find(child, name, type);
            if (result != null) return result;
        }
        return null;
    }
    private static <T> T edt(Supplier<T> action) throws Exception {
        AtomicReference<T> result = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> result.set(action.get()));
        return result.get();
    }
    private static void await(BooleanSupplier condition, String message) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        while (System.nanoTime() < deadline) { if (edt(condition::getAsBoolean)) return; Thread.sleep(20); }
        throw new AssertionError(message);
    }
    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
    public static void main(String[] args) throws Exception {
        reportWorkerRejectsDuplicatesRecoversAndLogsSafely();
        System.out.println("CaptureReportExportUiTest: PASS");
    }
}
