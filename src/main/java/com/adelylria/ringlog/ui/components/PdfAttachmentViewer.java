package com.adelylria.ringlog.ui.components;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.ActionEvent;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import javax.swing.AbstractAction;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.KeyStroke;
import javax.swing.SwingWorker;
import com.adelylria.ringlog.media.PdfAttachmentPreview;
import com.adelylria.ringlog.ui.theme.UiKit;

/** One on-demand page at a time; the containing gallery continues to navigate attachments. EDT only. */
public final class PdfAttachmentViewer extends JPanel {
    private final Path file;
    private final PageCanvas canvas = new PageCanvas();
    private final JButton previous = UiKit.secondaryButton("← Página anterior");
    private final JButton next = UiKit.secondaryButton("Página siguiente →");
    private final JButton retry = UiKit.secondaryButton("Reintentar");
    private final JLabel counter = UiKit.muted("");
    private final JTextArea status = new JTextArea();
    private PageWorker worker;
    private int pageIndex;
    private int pageCount;
    private long generation;
    private boolean loading;
    private boolean disposed;

    public PdfAttachmentViewer(Path path) {
        super(new BorderLayout(0, 8));
        file = Objects.requireNonNull(path, "path").toAbsolutePath().normalize();
        setName("pdfAttachmentViewer");
        setOpaque(false);
        getAccessibleContext().setAccessibleName("Visor de PDF adjunto");
        previous.setName("previousPdfPage");
        next.setName("nextPdfPage");
        retry.setName("retryPdfPage");
        counter.setName("pdfPageCounter");
        previous.addActionListener(event -> loadPage(pageIndex - 1));
        next.addActionListener(event -> loadPage(pageIndex + 1));
        retry.addActionListener(event -> loadPage(pageIndex));
        WrappingPanel navigation = new WrappingPanel(8, 6);
        navigation.add(previous);
        navigation.add(counter);
        navigation.add(next);
        navigation.add(retry);
        status.setName("pdfPreviewStatus");
        status.setEditable(false);
        status.setOpaque(false);
        status.setLineWrap(true);
        status.setWrapStyleWord(true);
        status.setFont(counter.getFont());
        status.setForeground(UiKit.mutedColor());
        status.getAccessibleContext().setAccessibleName("Estado de la vista previa del PDF");
        JPanel footer = new JPanel(new BorderLayout(0, 4));
        footer.setOpaque(false);
        footer.add(navigation, BorderLayout.NORTH);
        footer.add(status, BorderLayout.CENTER);
        add(canvas, BorderLayout.CENTER);
        add(footer, BorderLayout.SOUTH);
        pageKey("PAGE_UP", "previousPdfPage", previous);
        pageKey("PAGE_DOWN", "nextPdfPage", next);
        loadPage(0);
    }

    public void focusPage() { if (!disposed) canvas.requestFocusInWindow(); }

    public void dispose() {
        disposed = true;
        generation++;
        if (worker != null) worker.cancel(true);
        worker = null;
        canvas.clear();
        loading = false;
        previous.setEnabled(false);
        next.setEnabled(false);
        retry.setEnabled(false);
    }

    private void pageKey(String key, String name, JButton action) {
        getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke(key), name);
        getActionMap().put(name, new AbstractAction() {
            @Override public void actionPerformed(ActionEvent event) {
                if (action.isEnabled()) action.doClick();
            }
        });
    }

    private void loadPage(int requestedPage) {
        if (disposed || requestedPage < 0 || pageCount > 0 && requestedPage >= pageCount) return;
        generation++;
        if (worker != null) worker.cancel(true);
        canvas.clear();
        pageIndex = requestedPage;
        loading = true;
        retry.setVisible(false);
        showStatus("Cargando página " + (pageIndex + 1) + "…");
        updateNavigation();
        worker = new PageWorker(generation, requestedPage);
        worker.execute();
    }

    private void updateNavigation() {
        previous.setEnabled(!disposed && !loading && pageIndex > 0);
        next.setEnabled(!disposed && !loading && pageCount > 0 && pageIndex + 1 < pageCount);
        counter.setText(pageCount == 0 ? "PDF" : "Página " + (pageIndex + 1) + " de " + pageCount);
    }

    private void showStatus(String text) {
        status.setText(text);
        status.setVisible(!text.isEmpty());
        revalidate();
        repaint();
    }

    private final class PageWorker extends SwingWorker<PdfAttachmentPreview.Page, Void> {
        private final long requestedGeneration;
        private final int requestedPage;
        private PdfAttachmentPreview.Page produced;

        PageWorker(long requestedGeneration, int requestedPage) {
            this.requestedGeneration = requestedGeneration;
            this.requestedPage = requestedPage;
        }

        @Override protected PdfAttachmentPreview.Page doInBackground() throws Exception {
            PdfAttachmentPreview.Page page = PdfAttachmentPreview.render(file, requestedPage,
                    PdfAttachmentPreview.MAX_RENDER_EDGE, PdfAttachmentPreview.MAX_RENDER_EDGE);
            synchronized (this) {
                if (isCancelled()) { page.close(); return null; }
                produced = page;
            }
            return page;
        }

        @Override protected void done() {
            PdfAttachmentPreview.Page page;
            synchronized (this) { page = produced; produced = null; }
            if (disposed || requestedGeneration != generation || isCancelled()) {
                if (page != null) page.close();
                return;
            }
            try {
                get();
                if (page == null) return;
                pageCount = page.pageCount();
                canvas.showPage(page.image(), page.pageIndex());
                showStatus("");
            } catch (CancellationException ignored) {
                if (page != null) page.close();
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                if (page != null) page.close();
                showStatus("Se ha interrumpido la carga del PDF.");
                retry.setVisible(true);
            } catch (ExecutionException exception) {
                if (page != null) page.close();
                String message = exception.getCause() instanceof java.io.IOException failure
                        ? failure.getMessage() : "No se ha podido mostrar esta página del PDF.";
                showStatus(message);
                retry.setVisible(true);
            } finally {
                loading = false;
                worker = null;
                updateNavigation();
            }
        }
    }

    private static final class PageCanvas extends JPanel {
        private BufferedImage image;

        PageCanvas() {
            setName("pdfPageCanvas");
            setOpaque(false);
            setFocusable(true);
            setMinimumSize(new Dimension(0, 0));
            setPreferredSize(new Dimension(640, 480));
            getAccessibleContext().setAccessibleName("Página del PDF adjunto");
        }

        void showPage(BufferedImage page, int pageIndex) {
            clear();
            image = page;
            putClientProperty("RingLog.pdfPageIndex", pageIndex);
            getAccessibleContext().setAccessibleDescription("Página " + (pageIndex + 1) + " del PDF");
            repaint();
        }

        void clear() {
            if (image != null) image.flush();
            image = null;
            putClientProperty("RingLog.pdfPageIndex", null);
            repaint();
        }

        @Override protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            if (image == null || getWidth() <= 0 || getHeight() <= 0) return;
            double scale = Math.min((double) getWidth() / image.getWidth(), (double) getHeight() / image.getHeight());
            int width = Math.max(1, (int) Math.round(image.getWidth() * scale));
            int height = Math.max(1, (int) Math.round(image.getHeight() * scale));
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g.drawImage(image, (getWidth() - width) / 2, (getHeight() - height) / 2, width, height, null);
            } finally { g.dispose(); }
        }
    }
}
