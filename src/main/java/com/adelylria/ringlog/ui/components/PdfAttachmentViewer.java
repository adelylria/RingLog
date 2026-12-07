package com.adelylria.ringlog.ui.components;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.Point;
import java.awt.RenderingHints;
import java.awt.event.ActionEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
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
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JViewport;
import javax.swing.KeyStroke;
import javax.swing.SwingWorker;
import com.adelylria.ringlog.media.PdfAttachmentPreview;
import com.adelylria.ringlog.ui.theme.UiKit;

/** One on-demand page at a time; the containing gallery continues to navigate attachments. EDT only. */
public final class PdfAttachmentViewer extends JPanel {
    private static final int PAGE_PADDING = 8;
    private static final int ZOOM_STEP = 25;
    private static final int MAX_ZOOM = 300;

    private enum ZoomMode { FIT_WIDTH, FIT_PAGE, MANUAL }

    private final Path file;
    private final PageCanvas canvas = new PageCanvas();
    private final JScrollPane scroll = UiKit.scrollPane(canvas);
    private final JButton zoomOut = toolbarButton("−", "pdfZoomOut", "Alejar (Ctrl + −)");
    private final JButton zoomIn = toolbarButton("+", "pdfZoomIn", "Acercar (Ctrl + +)");
    private final JButton fitWidth = toolbarButton("Ajustar al ancho", "pdfZoomFitWidth", "Ajustar al ancho");
    private final JButton fitPage = toolbarButton("Página completa", "pdfZoomFitPage", "Ver la página completa");
    private final JLabel zoomLevel = UiKit.muted("100 %");
    private final JButton previous = toolbarButton("←", "previousPdfPage", "Página anterior");
    private final JButton next = toolbarButton("→", "nextPdfPage", "Página siguiente");
    private final JButton retry = UiKit.secondaryButton("Reintentar");
    private final JLabel counter = UiKit.muted("");
    private final JPanel navigation = buttonRow(previous, counter, next);
    private final JTextArea status = new JTextArea();
    private ZoomMode zoomMode = ZoomMode.FIT_WIDTH;
    private int manualZoom = 100;
    private double displayedZoom = 100;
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
        retry.setName("retryPdfPage");
        counter.setName("pdfPageCounter");
        scroll.setName("pdfPageScroll");
        scroll.setPreferredSize(new Dimension(640, 480));
        scroll.setMinimumSize(new Dimension(0, 0));
        scroll.getHorizontalScrollBar().setUnitIncrement(24);
        scroll.getVerticalScrollBar().setUnitIncrement(24);
        zoomLevel.setName("pdfZoomLevel");
        zoomLevel.setToolTipText("Zoom respecto al ancho disponible");
        zoomOut.addActionListener(event -> stepZoom(-1));
        zoomIn.addActionListener(event -> stepZoom(1));
        fitWidth.addActionListener(event -> setZoom(ZoomMode.FIT_WIDTH));
        fitPage.addActionListener(event -> setZoom(ZoomMode.FIT_PAGE));
        previous.addActionListener(event -> loadPage(pageIndex - 1));
        next.addActionListener(event -> loadPage(pageIndex + 1));
        retry.addActionListener(event -> loadPage(pageIndex));
        WrappingPanel toolbar = new WrappingPanel(8, 4);
        toolbar.add(buttonRow(zoomOut, zoomLevel, zoomIn));
        toolbar.add(fitWidth);
        toolbar.add(fitPage);
        toolbar.add(navigation);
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
        footer.add(status, BorderLayout.CENTER);
        footer.add(retry, BorderLayout.EAST);
        add(toolbar, BorderLayout.NORTH);
        add(scroll, BorderLayout.CENTER);
        add(footer, BorderLayout.SOUTH);
        for (JComponent component : new JComponent[]{this, scroll}) {
            buttonKey(component, "PAGE_UP", previous);
            buttonKey(component, "PAGE_DOWN", next);
        }
        for (String key : new String[]{"ctrl PLUS", "ctrl EQUALS", "ctrl ADD"}) buttonKey(this, key, zoomIn);
        for (String key : new String[]{"ctrl MINUS", "ctrl SUBTRACT"}) buttonKey(this, key, zoomOut);
        panKey("LEFT", scroll.getHorizontalScrollBar(), -1);
        panKey("RIGHT", scroll.getHorizontalScrollBar(), 1);
        panKey("UP", scroll.getVerticalScrollBar(), -1);
        panKey("DOWN", scroll.getVerticalScrollBar(), 1);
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
        updateZoomControls();
    }

    private static JButton toolbarButton(String text, String name, String description) {
        JButton button = UiKit.secondaryButton(text);
        button.setName(name);
        button.setFocusPainted(true);
        button.setMargin(new Insets(4, 9, 4, 9));
        button.putClientProperty("JButton.minimumWidth", 0);
        button.setToolTipText(description);
        button.getAccessibleContext().setAccessibleName(description);
        return button;
    }

    private static JPanel buttonRow(Component... controls) {
        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 0));
        row.setOpaque(false);
        for (Component control : controls) row.add(control);
        return row;
    }

    private static void buttonKey(JComponent component, String key, JButton action) {
        String name = action.getName();
        component.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke(key), name);
        component.getActionMap().put(name, new AbstractAction() {
            @Override public void actionPerformed(ActionEvent event) {
                if (action.isEnabled()) action.doClick(0);
            }
        });
    }

    private void panKey(String key, JScrollBar bar, int direction) {
        getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke(key), key);
        getActionMap().put(key, new AbstractAction() {
            @Override public void actionPerformed(ActionEvent event) {
                bar.setValue(bar.getValue() + direction * bar.getUnitIncrement(direction));
            }
        });
    }

    private void setZoom(ZoomMode mode) {
        zoomMode = mode;
        layoutPage(false);
    }

    private void stepZoom(int direction) {
        double steps = displayedZoom / ZOOM_STEP;
        int nextStep = direction > 0 ? (int) Math.floor(steps + 0.001) + 1
                : (int) Math.ceil(steps - 0.001) - 1;
        manualZoom = Math.max(ZOOM_STEP, Math.min(MAX_ZOOM, nextStep * ZOOM_STEP));
        setZoom(ZoomMode.MANUAL);
    }

    @Override public void doLayout() {
        super.doLayout();
        layoutPage(false);
    }

    private void layoutPage(boolean fromTop) {
        if (canvas.image == null || scroll.getWidth() <= 0 || scroll.getHeight() <= 0) return;
        // Reserve the vertical scrollbar in the width calculation so its visibility cannot change the zoom.
        int width = Math.max(1, scroll.getWidth() - scroll.getVerticalScrollBar().getPreferredSize().width
                - 2 * PAGE_PADDING);
        int height = Math.max(1, scroll.getHeight() - 2 * PAGE_PADDING);
        double widthScale = (double) width / canvas.image.getWidth();
        double scale = switch (zoomMode) {
            case FIT_WIDTH -> widthScale;
            case FIT_PAGE -> Math.min(widthScale, (double) height / canvas.image.getHeight());
            case MANUAL -> widthScale * manualZoom / 100;
        };
        displayedZoom = 100 * scale / widthScale;
        zoomLevel.setText(Math.max(1, (int) Math.round(displayedZoom)) + " %");
        updateZoomControls();

        JViewport viewport = scroll.getViewport();
        Point oldPosition = viewport.getViewPosition();
        Dimension oldPage = canvas.getPreferredSize();
        if (!canvas.setPageScale(scale) && !fromTop) return;
        scroll.doLayout();
        viewport.doLayout();
        if (fromTop) {
            viewport.setViewPosition(new Point());
        } else {
            Dimension page = canvas.getPreferredSize();
            Dimension view = viewport.getViewSize();
            Dimension extent = viewport.getExtentSize();
            viewport.setViewPosition(new Point(
                    scrollOffset(oldPosition.x, oldPage.width, page.width, view.width - extent.width),
                    scrollOffset(oldPosition.y, oldPage.height, page.height, view.height - extent.height)));
        }
    }

    private static int scrollOffset(int oldOffset, int oldSize, int newSize, int maximum) {
        int offset = (int) Math.round((double) oldOffset * newSize / Math.max(1, oldSize));
        return Math.max(0, Math.min(offset, maximum));
    }

    private void updateZoomControls() {
        boolean available = !disposed && !loading && canvas.image != null;
        zoomOut.setEnabled(available && displayedZoom > ZOOM_STEP + 0.001);
        zoomIn.setEnabled(available && displayedZoom < MAX_ZOOM - 0.001);
        fitWidth.setEnabled(available);
        fitPage.setEnabled(available);
    }

    private void loadPage(int requestedPage) {
        if (disposed || requestedPage < 0 || pageCount > 0 && requestedPage >= pageCount) return;
        generation++;
        if (worker != null) worker.cancel(true);
        canvas.clear();
        scroll.getViewport().setViewPosition(new Point());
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
        navigation.setVisible(pageCount > 1);
        updateZoomControls();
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
                layoutPage(true);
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
        private int pageWidth;
        private int pageHeight;

        PageCanvas() {
            setName("pdfPageCanvas");
            setOpaque(false);
            setFocusable(true);
            setMinimumSize(new Dimension(0, 0));
            setPageSize(0, 0);
            addMouseListener(new MouseAdapter() {
                @Override public void mousePressed(MouseEvent event) { requestFocusInWindow(); }
            });
            getAccessibleContext().setAccessibleName("Página del PDF adjunto");
        }

        void showPage(BufferedImage page, int pageIndex) {
            clear();
            image = page;
            putClientProperty("RingLog.pdfPageIndex", pageIndex);
            getAccessibleContext().setAccessibleDescription("Página " + (pageIndex + 1) + " del PDF");
            repaint();
        }

        boolean setPageScale(double scale) {
            int width = Math.max(1, (int) Math.round(image.getWidth() * scale));
            int height = Math.max(1, (int) Math.round(image.getHeight() * scale));
            if (width == pageWidth && height == pageHeight) return false;
            setPageSize(width, height);
            repaint();
            return true;
        }

        private void setPageSize(int width, int height) {
            pageWidth = width;
            pageHeight = height;
            setPreferredSize(new Dimension(width + 2 * PAGE_PADDING, height + 2 * PAGE_PADDING));
        }

        void clear() {
            if (image != null) image.flush();
            image = null;
            setPageSize(0, 0);
            putClientProperty("RingLog.pdfPageIndex", null);
            repaint();
        }

        @Override protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            if (image == null || pageWidth == 0 || pageHeight == 0) return;
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g.drawImage(image, (getWidth() - pageWidth) / 2, (getHeight() - pageHeight) / 2,
                        pageWidth, pageHeight, null);
            } finally { g.dispose(); }
        }
    }
}
