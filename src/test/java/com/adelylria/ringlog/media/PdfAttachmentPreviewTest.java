package com.adelylria.ringlog.media;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.SwingUtilities;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;

public final class PdfAttachmentPreviewTest {
    private PdfAttachmentPreviewTest() { }

    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("ringlog-pdf-preview-").toAbsolutePath().normalize();
        try {
            Path file = root.resolve("orientations.pdf");
            try (PDDocument document = new PDDocument()) {
                addPage(document, new PDRectangle(300, 600), null, 0);
                addPage(document, new PDRectangle(600, 300), null, 0);
                addPage(document, new PDRectangle(600, 300), null, 90);
                addPage(document, new PDRectangle(600, 300), null, 270);
                addPage(document, new PDRectangle(600, 300), null, 180);
                addPage(document, new PDRectangle(800, 600), new PDRectangle(100, 50, 400, 200), 0);
                document.save(file.toFile());
            }
            double[] expectedRatios = {0.5, 2, 0.5, 0.5, 2, 2};
            for (int index = 0; index < expectedRatios.length; index++) {
                try (var page = PdfAttachmentPreview.render(file, index, 1_200, 900)) {
                    var image = page.image();
                    require(page.pageIndex() == index && page.pageCount() == 6, "Render only the requested indexed page");
                    require(image.getWidth() <= 1_200 && image.getHeight() <= 900,
                            "A page must fit both requested dimensions after its rotation");
                    require(Math.abs((double) image.getWidth() / image.getHeight() - expectedRatios[index]) < 0.02,
                            "Portrait, landscape, crop boxes and quarter-turns must retain their displayed proportions");
                    int redX = index == 4 ? image.getWidth() * 3 / 4 : image.getWidth() / 4;
                    int redY = image.getHeight() / 2;
                    int blueX = index == 4 ? image.getWidth() / 4 : image.getWidth() * 3 / 4;
                    int blueY = redY;
                    if (index == 2 || index == 3) {
                        redX = blueX = image.getWidth() / 2;
                        redY = index == 2 ? image.getHeight() / 4 : image.getHeight() * 3 / 4;
                        blueY = index == 2 ? image.getHeight() * 3 / 4 : image.getHeight() / 4;
                    }
                    Color red = new Color(image.getRGB(redX, redY));
                    Color blue = new Color(image.getRGB(blueX, blueY));
                    require(red.getRed() > 200 && red.getBlue() < 40 && blue.getBlue() > 200 && blue.getRed() < 40,
                            "Rotation and crop must also position the actual page content correctly");
                }
            }
            Path huge = root.resolve("large-page.pdf");
            try (PDDocument document = new PDDocument()) {
                document.addPage(new PDPage(new PDRectangle(50_000, 50_000)));
                document.save(huge.toFile());
            }
            try (var page = PdfAttachmentPreview.render(huge, 0, Integer.MAX_VALUE, Integer.MAX_VALUE)) {
                require(page.image().getWidth() <= PdfAttachmentPreview.MAX_RENDER_EDGE
                                && page.image().getHeight() <= PdfAttachmentPreview.MAX_RENDER_EDGE
                                && (long) page.image().getWidth() * page.image().getHeight() <= PdfAttachmentPreview.MAX_RENDER_PIXELS,
                        "Unusually large pages and viewport sizes must never request an unbounded bitmap");
                Files.delete(huge);
                require(!Files.exists(huge), "Rendering must close the document even while its returned bitmap is in use");
            }
            Path encrypted = root.resolve("password.pdf");
            try (PDDocument document = new PDDocument()) {
                document.addPage(new PDPage());
                StandardProtectionPolicy protection = new StandardProtectionPolicy("owner-key", "reader-key", new AccessPermission());
                protection.setEncryptionKeyLength(128);
                document.protect(protection);
                document.save(encrypted.toFile());
            }
            expectFailure(() -> PdfAttachmentPreview.render(encrypted, 0, 900, 900), "contraseña");
            Path invalid = Files.writeString(root.resolve("invalid.pdf"), "not a PDF");
            expectFailure(() -> PdfAttachmentPreview.render(invalid, 0, 900, 900), "dañado");
            expectFailure(() -> PdfAttachmentPreview.render(root.resolve("missing.pdf"), 0, 900, 900), "disponible");
            expectFailure(() -> PdfAttachmentPreview.render(file, 6, 900, 900), "página");
            Path empty = root.resolve("empty.pdf");
            try (PDDocument document = new PDDocument()) { document.save(empty.toFile()); }
            expectFailure(() -> PdfAttachmentPreview.render(empty, 0, 900, 900), "páginas");
            Path largeFile = root.resolve("oversized.pdf");
            try (RandomAccessFile sparse = new RandomAccessFile(largeFile.toFile(), "rw")) {
                sparse.setLength(PdfAttachmentPreview.MAX_FILE_BYTES + 1);
            }
            expectFailure(() -> PdfAttachmentPreview.render(largeFile, 0, 900, 900), "50 MB");
            AtomicBoolean guarded = new AtomicBoolean();
            SwingUtilities.invokeAndWait(() -> {
                try { PdfAttachmentPreview.render(file, 0, 900, 900); }
                catch (IllegalStateException expected) { guarded.set(true); }
                catch (IOException exception) { throw new AssertionError(exception); }
            });
            require(guarded.get(), "PDF parsing and rendering must never run on Swing's EDT");
            verifySharedThumbnails(root, file);
            System.out.println("PdfAttachmentPreviewTest: PASS");
        } finally {
            Path temporaryRoot = Path.of(System.getProperty("java.io.tmpdir")).toAbsolutePath().normalize();
            require(root.startsWith(temporaryRoot) && !root.equals(temporaryRoot), "Only remove this isolated PDF test directory");
            try (var paths = Files.walk(root)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
            }
        }
    }

    private static void verifySharedThumbnails(Path root, Path file) throws Exception {
        int consumers = 6;
        var executor = Executors.newFixedThreadPool(consumers);
        var ready = new CountDownLatch(consumers);
        var start = new CountDownLatch(1);
        var requests = new ArrayList<Future<BufferedImage>>();
        BufferedImage first;
        try {
            for (int index = 0; index < consumers; index++) {
                requests.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    return PdfThumbnail.load(file);
                }));
            }
            require(ready.await(5, TimeUnit.SECONDS), "All thumbnail consumers must start together");
            start.countDown();
            first = requests.get(0).get(10, TimeUnit.SECONDS);
            require(first != null && first.getWidth() <= PdfThumbnail.MAX_WIDTH
                            && first.getHeight() <= PdfThumbnail.MAX_HEIGHT && first.getWidth() < first.getHeight(),
                    "Only the bounded first page must be shown as the PDF thumbnail");
            for (var request : requests) {
                require(request.get(10, TimeUnit.SECONDS) == first,
                        "Concurrent views of one PDF must share the same thumbnail");
            }
        } finally {
            executor.shutdownNow();
        }
        require(PdfThumbnail.load(root.resolve(".").resolve(file.getFileName())) == first,
                "Reopening through a normalized path must reuse the thumbnail");

        Path replaced = root.resolve("replaced.pdf");
        Files.writeString(replaced, "no PDF content");
        require(PdfThumbnail.load(replaced) == null && PdfThumbnail.load(replaced) == null,
                "A broken PDF must fall back without throwing in either view");
        try (PDDocument document = new PDDocument()) {
            addPage(document, new PDRectangle(480, 360), null, 0);
            document.save(replaced.toFile());
        }
        Files.setLastModifiedTime(replaced, FileTime.fromMillis(System.currentTimeMillis() + 2_000));
        BufferedImage replacement = PdfThumbnail.load(replaced);
        require(replacement != null && replacement.getWidth() > replacement.getHeight()
                        && PdfThumbnail.load(replaced) == replacement,
                "Replacing a PDF must invalidate a previous failed thumbnail and reuse the new one");

        Thread.currentThread().interrupt();
        try {
            require(PdfThumbnail.load(replaced) == null && Thread.currentThread().isInterrupted(),
                    "A cancelled view must leave the interrupted status intact");
        } finally {
            Thread.interrupted();
        }
        for (int index = 0; index < 24; index++) {
            Path unique = Files.copy(replaced, root.resolve("bounded-thumb-" + index + ".pdf"));
            require(PdfThumbnail.load(unique) != null, "The bounded cache must accept new thumbnails");
        }
        require(PdfThumbnail.load(file) != first, "Scrolling through many PDFs must evict old bitmaps");
    }

    private static void addPage(PDDocument document, PDRectangle media, PDRectangle crop, int rotation) throws IOException {
        PDPage page = new PDPage(media);
        if (crop != null) page.setCropBox(crop);
        page.setRotation(rotation);
        document.addPage(page);
        PDRectangle visible = page.getCropBox();
        try (PDPageContentStream content = new PDPageContentStream(document, page)) {
            content.setNonStrokingColor(Color.RED);
            content.addRect(visible.getLowerLeftX(), visible.getLowerLeftY(), visible.getWidth() / 2, visible.getHeight());
            content.fill();
            content.setNonStrokingColor(Color.BLUE);
            content.addRect(visible.getLowerLeftX() + visible.getWidth() / 2, visible.getLowerLeftY(),
                    visible.getWidth() / 2, visible.getHeight());
            content.fill();
        }
    }

    private static void expectFailure(Render operation, String messagePart) throws IOException {
        try (var ignored = operation.run()) { throw new AssertionError("Expected a clear PDF error: " + messagePart); }
        catch (IOException expected) {
            require(expected.getMessage().contains(messagePart), "The PDF error should explain the problem in Spanish");
        }
    }
    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
    @FunctionalInterface private interface Render { PdfAttachmentPreview.Page run() throws IOException; }
}
