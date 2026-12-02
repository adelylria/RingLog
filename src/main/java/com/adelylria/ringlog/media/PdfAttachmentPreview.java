package com.adelylria.ringlog.media;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.Semaphore;
import javax.swing.SwingUtilities;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.io.IOUtils;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;

/** Opens one PDF only for the requested page, with a bounded raster suitable for the 32-bit app. */
public final class PdfAttachmentPreview {
    public static final long MAX_FILE_BYTES = 50L * 1024 * 1024;
    public static final int MAX_RENDER_EDGE = 1_800;
    public static final long MAX_RENDER_PIXELS = 2_000_000L;
    private static final Semaphore RENDER_SLOT = new Semaphore(1, true);

    private PdfAttachmentPreview() { }

    /** The caller owns the returned bitmap. No document or other page is retained. Never call on the EDT. */
    public static Page render(Path file, int pageIndex, int maxWidth, int maxHeight) throws IOException {
        Objects.requireNonNull(file, "file");
        if (SwingUtilities.isEventDispatchThread()) {
            throw new IllegalStateException("La vista previa de PDF debe cargarse fuera del hilo de la interfaz.");
        }
        if (pageIndex < 0 || maxWidth < 1 || maxHeight < 1) {
            throw new IllegalArgumentException("Indica una página y un tamaño de vista previa válidos.");
        }
        if (!Files.isRegularFile(file) || !Files.isReadable(file)) {
            throw new IOException("No se puede leer el archivo PDF. Comprueba que sigue disponible.");
        }
        if (Files.size(file) > MAX_FILE_BYTES) {
            throw new IOException("El PDF supera el límite de 50 MB para la vista previa.");
        }
        try {
            RENDER_SLOT.acquire();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw interrupted();
        }
        try {
            checkInterrupted();
            return renderPage(file, pageIndex, Math.min(MAX_RENDER_EDGE, maxWidth),
                    Math.min(MAX_RENDER_EDGE, maxHeight));
        } catch (InvalidPasswordException exception) {
            throw new IOException("El PDF está protegido con contraseña y no se puede previsualizar.", exception);
        } catch (OutOfMemoryError exhausted) {
            throw new IOException("Esta página del PDF necesita demasiada memoria para mostrarse.", exhausted);
        } finally {
            RENDER_SLOT.release();
        }
    }

    private static Page renderPage(Path file, int pageIndex, int maxWidth, int maxHeight) throws IOException {
        try (PDDocument document = Loader.loadPDF(file.toFile(), IOUtils.createTempFileOnlyStreamCache())) {
            int pageCount = document.getNumberOfPages();
            if (pageCount == 0) throw new IOException("El PDF no contiene páginas para mostrar.");
            if (pageIndex >= pageCount) throw new IOException("La página solicitada ya no existe en el PDF.");
            var page = document.getPage(pageIndex);
            var crop = page.getCropBox();
            double width = crop.getWidth();
            double height = crop.getHeight();
            if (!Double.isFinite(width) || !Double.isFinite(height) || width <= 0 || height <= 0) {
                throw new IOException("La página del PDF no tiene un tamaño válido.");
            }
            int rotation = Math.floorMod(page.getRotation(), 360);
            boolean sideways = rotation == 90 || rotation == 270;
            double visibleWidth = sideways ? height : width;
            double visibleHeight = sideways ? width : height;
            // A one-pixel margin protects against rounding when PDFBox converts the scale back to floats.
            double scale = Math.min(Math.max(1, maxWidth - 1) / visibleWidth,
                    Math.max(1, maxHeight - 1) / visibleHeight);
            scale = Math.min(scale, Math.sqrt((MAX_RENDER_PIXELS - 4_000.0) / (width * height)));
            scale = Math.min(scale, 2.0); // At most 144 DPI, even for an unusually small page.
            if (!(scale > 0) || !Double.isFinite(scale)) {
                throw new IOException("No se puede calcular una vista previa de esta página del PDF.");
            }
            checkInterrupted();
            PDFRenderer renderer = new PDFRenderer(document);
            renderer.setSubsamplingAllowed(true);
            BufferedImage image = renderer.renderImage(pageIndex, (float) scale, ImageType.RGB);
            if (Thread.currentThread().isInterrupted()) {
                image.flush();
                throw interrupted();
            }
            if (image.getWidth() > maxWidth || image.getHeight() > maxHeight
                    || (long) image.getWidth() * image.getHeight() > MAX_RENDER_PIXELS) {
                image.flush();
                throw new IOException("La página del PDF supera el tamaño permitido para la vista previa.");
            }
            return new Page(image, pageIndex, pageCount);
        } catch (InvalidPasswordException | InterruptedIOException exception) {
            throw exception;
        } catch (IOException exception) {
            if (exception.getMessage() != null && (exception.getMessage().startsWith("El PDF")
                    || exception.getMessage().startsWith("La página") || exception.getMessage().startsWith("No se puede calcular"))) {
                throw exception;
            }
            throw new IOException("No se ha podido abrir este PDF. El archivo puede estar dañado o incompleto.", exception);
        } catch (RuntimeException exception) {
            throw new IOException("No se ha podido mostrar esta página del PDF.", exception);
        }
    }

    private static void checkInterrupted() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) throw interrupted();
    }

    private static InterruptedIOException interrupted() {
        return new InterruptedIOException("Se ha cancelado la carga de la página del PDF.");
    }

    public record Page(BufferedImage image, int pageIndex, int pageCount) implements AutoCloseable {
        @Override public void close() { image.flush(); }
    }
}
