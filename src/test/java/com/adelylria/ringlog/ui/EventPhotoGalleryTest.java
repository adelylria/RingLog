package com.adelylria.ringlog.ui;

import java.awt.Component;
import java.awt.Container;
import java.awt.Color;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import javax.imageio.ImageIO;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import com.adelylria.ringlog.media.PhotoImages;
import com.adelylria.ringlog.media.PdfThumbnail;
import com.adelylria.ringlog.ui.components.EventPhotoGallery;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;

public final class EventPhotoGalleryTest {
    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("ringlog-photo-gallery-").toAbsolutePath().normalize();
        try {
            Path portrait = root.resolve("portrait.png");
            Path landscape = root.resolve("landscape.png");
            BufferedImage source = new BufferedImage(200, 600, BufferedImage.TYPE_INT_RGB);
            var graphics = source.createGraphics();
            graphics.setColor(Color.MAGENTA);
            graphics.fillRect(0, 0, 200, 600);
            graphics.setColor(Color.RED);
            graphics.fillRect(0, 0, 200, 20);
            graphics.setColor(Color.BLUE);
            graphics.fillRect(0, 580, 200, 20);
            graphics.dispose();
            ImageIO.write(source, "png", portrait.toFile());
            ImageIO.write(new BufferedImage(1200, 300, BufferedImage.TYPE_INT_RGB), "png", landscape.toFile());
            var preview = PhotoImages.load(landscape, 400, 200).image();
            require(preview.getWidth() <= 400 && preview.getHeight() <= 200,
                    "Image decoding must be bounded before a preview is painted");
            AtomicInteger addRequests = new AtomicInteger();
            AtomicInteger openedPhoto = new AtomicInteger(-1);
            EventPhotoGallery[] holder = new EventPhotoGallery[1];
            SwingUtilities.invokeAndWait(() -> {
                var empty = new EventPhotoGallery(List.of(), addRequests::incrementAndGet);
                require(find(empty, "photoCounter", JLabel.class).getText().equals("Sin fotos ni PDF"),
                        "An empty record needs an explicit photo state");
                JButton add = find(empty, "addEventPhoto", JButton.class);
                require(add.getText().isEmpty() && add.getIcon() != null,
                        "The add action should be a compact icon, not a large text button");
                require(add.getPreferredSize().width <= 36 && add.getPreferredSize().height <= 36,
                        "The add action should not take another row below the photo");
                require("Añadir foto o PDF".equals(add.getAccessibleContext().getAccessibleName())
                                && add.getToolTipText().contains("Añadir"),
                        "An icon-only action still needs a tooltip and an accessible name");
                JPanel canvas = find(empty, "eventPhotoPreview", JPanel.class);
                require(SwingUtilities.isDescendingFrom(add, canvas),
                        "The add icon should sit inside the photo preview");
                empty.setSize(300, empty.getPreferredSize().height);
                layout(empty);
                var position = SwingUtilities.convertPoint(add.getParent(), add.getLocation(), canvas);
                require(position.x > canvas.getWidth() / 2 && position.y < 20
                                && position.x + add.getWidth() <= canvas.getWidth(),
                        "The icon should remain in the top-right corner at narrower widths");
                JPanel footer = find(empty, "photoGalleryFooter", JPanel.class);
                require(!footer.isVisible(), "An empty gallery should not reserve a footer row");
                empty.setStatus("No se pudo guardar la fotografía.");
                require(footer.isVisible() && find(empty, "photoSaveStatus", JTextArea.class).isVisible(),
                        "Compact controls must not hide save errors");
                empty.setStatus(null);
                require(!footer.isVisible(), "Clearing a status should reclaim the footer space");
                add.doClick();
                require(addRequests.get() == 1, "Adding a photo must be available inside the bird card");
                empty.setMutationActionsEnabled(false);
                require(!find(empty, "addEventPhoto", JButton.class).isEnabled(),
                        "A consistent portable snapshot must disable the add action");
                var readOnly = new EventPhotoGallery(List.of(portrait.toString()), null);
                require(find(readOnly, "addEventPhoto", JButton.class) == null,
                        "Portable galleries must not offer mutation actions");
                require(!find(readOnly, "photoGalleryFooter", JPanel.class).isVisible(),
                        "One photo needs no navigation row");
                require(!find(readOnly, "previousEventPhoto", JButton.class).isVisible()
                                && !find(readOnly, "nextEventPhoto", JButton.class).isVisible()
                                && !find(readOnly, "photoCounter", JLabel.class).isVisible(),
                        "A single photo must have no arrows or counter");
                holder[0] = new EventPhotoGallery(List.of(portrait.toString(), landscape.toString()),
                        () -> { }, openedPhoto::set);
            });
            EventPhotoGallery gallery = holder[0];
            waitForPhoto(gallery);
            SwingUtilities.invokeAndWait(() -> {
                require(!find(gallery, "photoGalleryFooter", JPanel.class).isVisible(),
                        "Navigation should overlay the image instead of reserving a footer row");
                JPanel canvas = find(gallery, "eventPhotoPreview", JPanel.class);
                require(SwingUtilities.isDescendingFrom(find(gallery, "nextEventPhoto", JButton.class), canvas),
                        "Navigation must be integrated into the image");
                BufferedImage painted = render(gallery, 300, 210);
                require(painted.getRGB(4, 105) == Color.MAGENTA.getRGB()
                                && painted.getRGB(295, 105) == Color.MAGENTA.getRGB(),
                        "The thumbnail must fill its frame without side bands");
                var clipped = new BufferedImage(300, 210, BufferedImage.TYPE_INT_RGB);
                var clippedGraphics = clipped.createGraphics();
                clippedGraphics.setColor(Color.YELLOW);
                clippedGraphics.fillRect(0, 0, 300, 210);
                clippedGraphics.setClip(0, 0, 300, 40);
                gallery.paint(clippedGraphics);
                clippedGraphics.dispose();
                require(clipped.getRGB(150, 105) == Color.YELLOW.getRGB(),
                        "A scrolled photo must respect the viewport clip and never cover fixed form actions");
                canvas.dispatchEvent(new MouseEvent(canvas, MouseEvent.MOUSE_CLICKED, 0, 0,
                        150, 100, 1, false, MouseEvent.BUTTON1));
                require(openedPhoto.get() == 0, "Click should enlarge the selected photo");
                require(find(gallery, "photoCounter", JLabel.class).getText().equals("1 / 2"),
                        "A record can have a list of several photographs");
                find(gallery, "nextEventPhoto", JButton.class).doClick();
                require(find(gallery, "photoCounter", JLabel.class).getText().equals("2 / 2"),
                        "Next must navigate within this record's photos");
            });
            waitForPhoto(gallery);
            SwingUtilities.invokeAndWait(() -> {
                JPanel canvas = find(gallery, "eventPhotoPreview", JPanel.class);
                canvas.getActionMap().get("openPhoto").actionPerformed(null);
                require(openedPhoto.get() == 1, "Keyboard opening must use the currently selected photo");
                find(gallery, "previousEventPhoto", JButton.class).doClick();
                require(find(gallery, "photoCounter", JLabel.class).getText().equals("1 / 2"),
                        "Previous must navigate back without changing the record");
                holder[0] = new EventPhotoGallery(List.of(root.resolve("missing.png").toString()),
                        null, openedPhoto::set);
            });
            for (int attempt = 0; attempt < 100; attempt++) {
                boolean[] done = {false};
                SwingUtilities.invokeAndWait(() -> done[0] = "missing".equals(
                        find(holder[0], "eventPhotoPreview", javax.swing.JPanel.class).getClientProperty("photoState")));
                if (done[0]) break;
                if (attempt == 99) throw new AssertionError("Missing files must show a safe placeholder");
                Thread.sleep(20);
            }
            SwingUtilities.invokeAndWait(() -> {
                find(holder[0], "eventPhotoPreview", JPanel.class).getActionMap().get("openPhoto")
                        .actionPerformed(null);
                require(openedPhoto.get() == 1, "A missing file must not offer a broken enlarged view");
                holder[0].dispose();
                holder[0] = EventPhotoGallery.expanded(List.of(portrait.toString()), 0);
            });
            waitForPhoto(holder[0]);
            SwingUtilities.invokeAndWait(() -> {
                BufferedImage expanded = render(holder[0], 800, 600);
                require(expanded.getRGB(400, 5) == Color.RED.getRGB()
                                && expanded.getRGB(400, 594) == Color.BLUE.getRGB(),
                        "The enlarged view must show the complete photo, without cropping its ends");
                require(find(holder[0], "addEventPhoto", JButton.class) == null,
                        "The enlarged viewer must remain read-only");
                require(!find(holder[0], "previousEventPhoto", JButton.class).isVisible()
                                && !find(holder[0], "nextEventPhoto", JButton.class).isVisible()
                                && !find(holder[0], "photoCounter", JLabel.class).isVisible(),
                        "The enlarged viewer must also hide navigation for a single image");
                gallery.dispose();
                holder[0].dispose();
            });
            pdfThumbnailsLoadOnlyWhenPaintedAndKeepDocumentsOpenable(root, landscape);
        } finally {
            Path temporaryRoot = Path.of(System.getProperty("java.io.tmpdir")).toAbsolutePath().normalize();
            require(root.startsWith(temporaryRoot) && !root.equals(temporaryRoot),
                    "Only this test's isolated gallery directory may be removed");
            try (var files = Files.walk(root)) {
                for (Path file : files.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(file);
            }
        }
        System.out.println("EventPhotoGalleryTest: PASS");
    }

    private static void pdfThumbnailsLoadOnlyWhenPaintedAndKeepDocumentsOpenable(Path root, Path image)
            throws Exception {
        Path pdf = root.resolve("portrait-document.PDF");
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage(new PDRectangle(200, 600));
            document.addPage(page);
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                content.setNonStrokingColor(Color.MAGENTA);
                content.addRect(0, 0, 200, 600);
                content.fill();
                content.setNonStrokingColor(Color.RED);
                content.addRect(0, 580, 200, 20);
                content.fill();
                content.setNonStrokingColor(Color.BLUE);
                content.addRect(0, 0, 200, 20);
                content.fill();
            }
            document.save(pdf.toFile());
        }
        AtomicInteger opens = new AtomicInteger();
        EventPhotoGallery[] single = new EventPhotoGallery[1];
        EventPhotoGallery[] second = new EventPhotoGallery[1];
        EventPhotoGallery[] switching = new EventPhotoGallery[1];
        EventPhotoGallery[] failed = new EventPhotoGallery[1];
        EventPhotoGallery[] enlarged = new EventPhotoGallery[1];
        Path invalid = Files.writeString(root.resolve("broken-document.pdf"), "not a PDF");
        try {
            SwingUtilities.invokeAndWait(() -> {
                single[0] = new EventPhotoGallery(List.of(pdf.toString()), null, index -> opens.incrementAndGet());
                JPanel canvas = find(single[0], "eventPhotoPreview", JPanel.class);
                require("document".equals(canvas.getClientProperty("photoState"))
                                && "idle".equals(canvas.getClientProperty("pdfThumbnailState")),
                        "Selecting a PDF must remain lightweight until its canvas is actually painted");
                require(find(single[0], "pdfPageCounter", JLabel.class) == null,
                        "The compact PDF gallery must not create the full PDF viewer");
                canvas.getActionMap().get("openPhoto").actionPerformed(null);
                require(opens.get() == 1 && canvas.isFocusable()
                                && "Abrir documento PDF".equals(canvas.getAccessibleContext().getAccessibleName()),
                        "A PDF must remain clickable and keyboard-accessible before its thumbnail loads");
                render(single[0], 300, 210);
                require("loading".equals(canvas.getClientProperty("pdfThumbnailState"))
                                && "document".equals(canvas.getClientProperty("photoState")),
                        "Painting must schedule an asynchronous thumbnail without changing the document state");
                canvas.getActionMap().get("openPhoto").actionPerformed(null);
                require(opens.get() == 2, "Loading the optional thumbnail must not block opening the PDF");
            });
            waitFor(() -> "loaded".equals(find(single[0], "eventPhotoPreview", JPanel.class)
                    .getClientProperty("pdfThumbnailState")), "The first-page thumbnail should load asynchronously");
            BufferedImage shared = PdfThumbnail.load(pdf);
            require(shared != null && shared.getWidth() <= PdfThumbnail.MAX_WIDTH && shared.getHeight() <= PdfThumbnail.MAX_HEIGHT,
                    "The gallery must use a bounded shared PDF thumbnail");
            SwingUtilities.invokeAndWait(() -> {
                BufferedImage painted = render(single[0], 300, 210);
                require(painted.getRGB(150, 5) == Color.RED.getRGB()
                                && painted.getRGB(150, 205) == Color.BLUE.getRGB()
                                && painted.getRGB(4, 105) != Color.MAGENTA.getRGB(),
                        "A portrait PDF thumbnail must contain the entire first page instead of cropping its ends");
                second[0] = new EventPhotoGallery(List.of(pdf.toString()), null, index -> { });
                render(second[0], 300, 210);
            });
            waitFor(() -> "loaded".equals(find(second[0], "eventPhotoPreview", JPanel.class)
                    .getClientProperty("pdfThumbnailState")), "Another gallery must be able to reuse the PDF thumbnail");
            SwingUtilities.invokeAndWait(() -> {
                single[0].dispose();
                BufferedImage painted = render(second[0], 300, 210);
                require(painted.getRGB(150, 5) == Color.RED.getRGB() && painted.getRGB(150, 205) == Color.BLUE.getRGB(),
                        "Disposing one gallery must leave the shared thumbnail usable by another gallery");
                switching[0] = new EventPhotoGallery(List.of(pdf.toString(), image.toString()), null, index -> { });
                render(switching[0], 300, 210);
                switching[0].showPhoto(1);
            });
            waitForPhoto(switching[0]);
            SwingUtilities.invokeAndWait(() -> {
                JPanel canvas = find(switching[0], "eventPhotoPreview", JPanel.class);
                require(canvas.getClientProperty("pdfThumbnailState") == null
                                && render(switching[0], 300, 210).getRGB(150, 105) == Color.BLACK.getRGB(),
                        "A cancelled PDF thumbnail must never overwrite the newly selected photograph");
                failed[0] = new EventPhotoGallery(List.of(invalid.toString()), null, index -> opens.incrementAndGet());
                render(failed[0], 300, 210);
            });
            waitFor(() -> "unavailable".equals(find(failed[0], "eventPhotoPreview", JPanel.class)
                    .getClientProperty("pdfThumbnailState")), "A malformed PDF must fall back to its document tile");
            SwingUtilities.invokeAndWait(() -> {
                JPanel canvas = find(failed[0], "eventPhotoPreview", JPanel.class);
                require("document".equals(canvas.getClientProperty("photoState")) && canvas.isFocusable()
                                && canvas.getToolTipText().contains("PDF"),
                        "A failed thumbnail must retain the useful PDF fallback and its open action");
                canvas.getActionMap().get("openPhoto").actionPerformed(null);
                require(opens.get() == 3, "A thumbnail failure must not prevent opening the original PDF");
                enlarged[0] = EventPhotoGallery.expanded(List.of(pdf.toString()), 0);
                render(enlarged[0], 600, 450);
                require(find(enlarged[0], "eventPhotoPreview", JPanel.class).getClientProperty("pdfThumbnailState") == null,
                        "The enlarged viewer must load only its requested full page, without a second thumbnail job");
            });
            waitFor(() -> {
                JPanel canvas = find(enlarged[0], "pdfPageCanvas", JPanel.class);
                return canvas != null && Integer.valueOf(0).equals(canvas.getClientProperty("RingLog.pdfPageIndex"));
            }, "The existing enlarged PDF viewer must still render the original document");
            require(PdfThumbnail.load(pdf) == shared, "Gallery navigation must keep using the shared cached bitmap");
        } finally {
            SwingUtilities.invokeAndWait(() -> {
                for (EventPhotoGallery[] gallery : List.of(single, second, switching, failed, enlarged)) {
                    if (gallery[0] != null) gallery[0].dispose();
                }
            });
        }
    }

    private static void waitFor(BooleanSupplier condition, String message) throws Exception {
        for (int attempt = 0; attempt < 150; attempt++) {
            boolean[] complete = {false};
            SwingUtilities.invokeAndWait(() -> complete[0] = condition.getAsBoolean());
            if (complete[0]) return;
            Thread.sleep(20);
        }
        throw new AssertionError(message);
    }

    private static void waitForPhoto(EventPhotoGallery gallery) throws Exception {
        for (int attempt = 0; attempt < 100; attempt++) {
            boolean[] loaded = {false};
            SwingUtilities.invokeAndWait(() -> loaded[0] = "loaded".equals(
                    find(gallery, "eventPhotoPreview", javax.swing.JPanel.class).getClientProperty("photoState")));
            if (loaded[0]) return;
            Thread.sleep(20);
        }
        throw new AssertionError("The image should load asynchronously");
    }

    private static <T extends Component> T find(Component root, String name, Class<T> type) {
        if (name.equals(root.getName()) && type.isInstance(root)) return type.cast(root);
        if (root instanceof Container parent) for (Component child : parent.getComponents()) {
            T found = find(child, name, type);
            if (found != null) return found;
        }
        return null;
    }

    private static void layout(Container parent) {
        parent.doLayout();
        for (Component child : parent.getComponents()) {
            if (child instanceof Container container) layout(container);
        }
    }

    private static BufferedImage render(EventPhotoGallery gallery, int width, int height) {
        gallery.setSize(width, height);
        layout(gallery);
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        var graphics = image.createGraphics();
        gallery.paint(graphics);
        graphics.dispose();
        return image;
    }

    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
