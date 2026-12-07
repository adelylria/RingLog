package com.adelylria.ringlog.ui;

import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Point;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.KeyStroke;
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
            onEdt(() -> {
                viewer[0] = new PdfAttachmentViewer(file);
                viewer[0].setSize(420, 360);
                viewer[0].doLayout();
            });
            await(() -> shownPage(viewer[0], 0, 3), "Only the requested first page should load initially");
            // Zoom must still work when the source file is temporarily unavailable.
            Path detached = Files.move(file, root.resolve("detached.pdf"));
            try {
                onEdt(() -> verifyZoom(viewer[0]));
            } finally {
                Files.move(detached, file);
            }
            onEdt(() -> {
                require(!find(viewer[0], "previousPdfPage", JButton.class).isEnabled()
                                && find(viewer[0], "nextPdfPage", JButton.class).isEnabled(),
                        "Page navigation must respect the first-page boundary");
                find(viewer[0], "nextPdfPage", JButton.class).doClick();
                require(!find(viewer[0], "nextPdfPage", JButton.class).isEnabled(),
                        "Only one requested page should be loading at a time");
            });
            await(() -> shownPage(viewer[0], 1, 3), "The next page should load on demand");
            onEdt(() -> {
                JScrollPane scroll = find(viewer[0], "pdfPageScroll", JScrollPane.class);
                require(scroll.getViewport().getViewPosition().equals(new Point())
                                && "125 %".equals(find(viewer[0], "pdfZoomLevel", JLabel.class).getText()),
                        "Changing page must keep the zoom and start at the top");
                find(viewer[0], "pdfZoomFitPage", JButton.class).doClick(0);
                require(!scroll.getHorizontalScrollBar().isVisible() && !scroll.getVerticalScrollBar().isVisible(),
                        "A landscape page must fit completely in the viewport");
                find(viewer[0], "nextPdfPage", JButton.class).doClick();
            });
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
                require(!find(failed[0], "pdfZoomIn", JButton.class).isEnabled(),
                        "Zoom must be unavailable when no page was loaded");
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

    private static void verifyZoom(PdfAttachmentViewer viewer) {
        JScrollPane scroll = find(viewer, "pdfPageScroll", JScrollPane.class);
        JPanel canvas = find(viewer, "pdfPageCanvas", JPanel.class);
        JLabel zoom = find(viewer, "pdfZoomLevel", JLabel.class);
        JButton zoomIn = find(viewer, "pdfZoomIn", JButton.class);
        JButton zoomOut = find(viewer, "pdfZoomOut", JButton.class);
        Dimension atWidth = canvas.getPreferredSize();
        require("100 %".equals(zoom.getText()) && scroll.getVerticalScrollBar().isVisible()
                        && !scroll.getHorizontalScrollBar().isVisible(),
                "A portrait PDF should open at the readable width with vertical scrolling");
        find(viewer, "pdfZoomFitPage", JButton.class).doClick(0);
        require(canvas.getPreferredSize().width < atWidth.width
                        && !scroll.getHorizontalScrollBar().isVisible() && !scroll.getVerticalScrollBar().isVisible(),
                "Fit Page must show all of a portrait page in a small window");
        find(viewer, "pdfZoomFitWidth", JButton.class).doClick(0);
        require(atWidth.equals(canvas.getPreferredSize()), "Fit Width must restore the opening size");

        scroll.getViewport().setViewPosition(new Point(0, 90));
        zoomIn.doClick(0);
        require("125 %".equals(zoom.getText()) && canvas.getPreferredSize().width > atWidth.width
                        && scroll.getHorizontalScrollBar().isVisible() && scroll.getVerticalScrollBar().isVisible()
                        && scroll.getViewport().getViewPosition().y > 90,
                "Zoom in must enlarge both axes, allow panning and preserve the reading position");
        Object panRight = viewer.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
                .get(KeyStroke.getKeyStroke("RIGHT"));
        viewer.getActionMap().get(panRight).actionPerformed(null);
        require(scroll.getViewport().getViewPosition().x > 0,
                "Arrow keys must scroll the PDF even when focus is on a zoom button");
        zoomOut.doClick(0);
        require(atWidth.equals(canvas.getPreferredSize()) && !scroll.getHorizontalScrollBar().isVisible(),
                "Zoom out must shrink the page and remove unnecessary scrollbars");
        viewer.setSize(365, 320);
        viewer.doLayout();
        require(canvas.getPreferredSize().width < atWidth.width && "100 %".equals(zoom.getText()),
                "A narrower window must resize the fitted PDF without changing the zoom level");
        for (int step = 0; step < 15; step++) zoomIn.doClick(0);
        require("300 %".equals(zoom.getText()) && !zoomIn.isEnabled(), "Zoom must have an upper bound");
        for (int step = 0; step < 15; step++) zoomOut.doClick(0);
        require("25 %".equals(zoom.getText()) && !zoomOut.isEnabled(), "Zoom must have a lower bound");
        find(viewer, "pdfZoomFitWidth", JButton.class).doClick(0);
        zoomIn.doClick(0);
        require(shownPage(viewer, 0, 3), "Zoom and resize must reuse the visible page without reloading it");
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
