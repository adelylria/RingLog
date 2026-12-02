package com.adelylria.ringlog.ui;

import java.awt.Component;
import java.awt.Container;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import com.adelylria.ringlog.ui.components.PdfAttachmentViewer;

public final class PdfAttachmentViewerTest {
    private PdfAttachmentViewerTest() { }

    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("ringlog-pdf-viewer-").toAbsolutePath().normalize();
        PdfAttachmentViewer[] viewer = new PdfAttachmentViewer[1];
        PdfAttachmentViewer[] failed = new PdfAttachmentViewer[1];
        PdfAttachmentViewer[] cancelled = new PdfAttachmentViewer[1];
        try {
            Path file = root.resolve("pages.pdf");
            try (PDDocument document = new PDDocument()) {
                document.addPage(new PDPage(new PDRectangle(300, 600)));
                document.addPage(new PDPage(new PDRectangle(600, 300)));
                PDPage rotated = new PDPage(new PDRectangle(600, 300));
                rotated.setRotation(90);
                document.addPage(rotated);
                document.save(file.toFile());
            }
            onEdt(() -> viewer[0] = new PdfAttachmentViewer(file));
            await(() -> shownPage(viewer[0], 0, 3), "Only the requested first page should load initially");
            onEdt(() -> {
                require(!find(viewer[0], "previousPdfPage", JButton.class).isEnabled()
                                && find(viewer[0], "nextPdfPage", JButton.class).isEnabled(),
                        "Page navigation must respect the first-page boundary");
                find(viewer[0], "nextPdfPage", JButton.class).doClick();
                require(!find(viewer[0], "nextPdfPage", JButton.class).isEnabled(),
                        "Only one requested page should be loading at a time");
            });
            await(() -> shownPage(viewer[0], 1, 3), "The next page should load on demand");
            onEdt(() -> find(viewer[0], "nextPdfPage", JButton.class).doClick());
            await(() -> shownPage(viewer[0], 2, 3), "A rotated third page should load on demand");
            onEdt(() -> {
                require(!find(viewer[0], "nextPdfPage", JButton.class).isEnabled(), "The final page must disable Next");
                find(viewer[0], "previousPdfPage", JButton.class).doClick();
            });
            await(() -> shownPage(viewer[0], 1, 3), "Previous must reopen the requested page");
            onEdt(() -> {
                viewer[0].dispose();
                require(find(viewer[0], "pdfPageCanvas", JPanel.class).getClientProperty("RingLog.pdfPageIndex") == null
                                && !find(viewer[0], "previousPdfPage", JButton.class).isEnabled()
                                && !find(viewer[0], "nextPdfPage", JButton.class).isEnabled(),
                        "Disposal must release the displayed bitmap and disable navigation");
                cancelled[0] = new PdfAttachmentViewer(file);
                cancelled[0].dispose();
                failed[0] = new PdfAttachmentViewer(root.resolve("missing.pdf"));
            });
            await(() -> find(failed[0], "pdfPreviewStatus", JTextArea.class).getText().contains("disponible"),
                    "An unreadable attachment must show a clear Spanish error");
            onEdt(() -> {
                require(find(failed[0], "retryPdfPage", JButton.class).isVisible(), "A failed page should offer Retry");
                require(find(cancelled[0], "pdfPageCanvas", JPanel.class).getClientProperty("RingLog.pdfPageIndex") == null
                                && !find(cancelled[0], "nextPdfPage", JButton.class).isEnabled(),
                        "A cancelled render must not revive a viewer after disposal");
            });
            System.out.println("PdfAttachmentViewerTest: PASS");
        } finally {
            onEdt(() -> {
                if (viewer[0] != null) viewer[0].dispose();
                if (failed[0] != null) failed[0].dispose();
                if (cancelled[0] != null) cancelled[0].dispose();
            });
            Path temporaryRoot = Path.of(System.getProperty("java.io.tmpdir")).toAbsolutePath().normalize();
            require(root.startsWith(temporaryRoot) && !root.equals(temporaryRoot), "Only remove this isolated PDF viewer test directory");
            try (var paths = Files.walk(root)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
            }
        }
    }

    private static boolean shownPage(PdfAttachmentViewer viewer, int index, int pageCount) {
        return Integer.valueOf(index).equals(find(viewer, "pdfPageCanvas", JPanel.class).getClientProperty("RingLog.pdfPageIndex"))
                && ("Página " + (index + 1) + " de " + pageCount).equals(find(viewer, "pdfPageCounter", JLabel.class).getText())
                && !find(viewer, "pdfPreviewStatus", JTextArea.class).isVisible();
    }
    private static <T extends Component> T find(Component root, String name, Class<T> type) {
        if (type.isInstance(root) && name.equals(root.getName())) return type.cast(root);
        if (root instanceof Container parent) for (Component child : parent.getComponents()) {
            T found = find(child, name, type);
            if (found != null) return found;
        }
        return null;
    }
    private static void onEdt(Runnable action) throws Exception { SwingUtilities.invokeAndWait(action); }
    private static void await(BooleanSupplier condition, String message) throws Exception {
        for (int attempt = 0; attempt < 200; attempt++) {
            AtomicReference<Boolean> complete = new AtomicReference<>();
            onEdt(() -> complete.set(condition.getAsBoolean()));
            if (complete.get()) return;
            Thread.sleep(25);
        }
        throw new AssertionError(message);
    }
    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
