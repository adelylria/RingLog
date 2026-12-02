package com.adelylria.ringlog.importexport;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import javax.imageio.ImageIO;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;

import com.adelylria.ringlog.application.DataMutationCoordinator;
import com.adelylria.ringlog.backup.BackupExportService;
import com.adelylria.ringlog.database.Database;
import com.adelylria.ringlog.importer.LegacyImportService;
import com.adelylria.ringlog.importexport.nativeformat.RingLogExporter;
import com.adelylria.ringlog.importexport.service.ImportExecutionResult;
import com.adelylria.ringlog.importexport.service.ImportTransactionService;
import com.adelylria.ringlog.portable.InstalledDistribution;
import com.adelylria.ringlog.portable.PortableCopyService;
import com.adelylria.ringlog.portable.PortableCopyValidator;
import com.adelylria.ringlog.storage.AppPaths;
import com.adelylria.ringlog.storage.MediaPathResolver;
import com.adelylria.ringlog.storage.PhotoArea;
import com.adelylria.ringlog.storage.PortableAppPaths;

/** Attachments are copied as original binaries; PDF previews must never replace them. */
public final class EventAttachmentTransportTest {
    private EventAttachmentTransportTest() { }

    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("ringlog-attachment-transport-");
        try {
            List<Attachment> attachments = attachments();
            AppPaths source = AppPaths.forDataRoot(root.resolve("source"));
            createSource(source, attachments);
            assertAttachments(source, attachments, true);
            Path nativeFile = new RingLogExporter(source.databasePath().toString())
                    .exportTo(root.resolve("native-attachments")).file();
            Path backup = new BackupExportService(source.databasePath().toString())
                    .exportTo(root.resolve("backup-attachments")).file();
            require(nativeFile.toString().endsWith(".zip"), "Original PDF and PNG must be included as native ZIP binaries");
            for (Path file : List.of(nativeFile, backup)) {
                AppPaths target = AppPaths.forDataRoot(root.resolve("restore-" + file.getFileName()));
                try (ImportPlan plan = new ImportCoordinator().analyze(file)) {
                    int count = plan.nativeModel() == null ? plan.backupV3Model().photos().size()
                            : plan.nativeModel().rows("photos").size();
                    require(count == 2, "Analysis must count the PDF and existing image independently");
                    ImportTransactionService importer = new ImportTransactionService(target.databasePath().toString(), target);
                    require(importer.execute(plan).status() == ImportExecutionResult.Status.APPLIED,
                            "Mixed PDF and image attachments must restore normally");
                    require(importer.execute(plan).status() == ImportExecutionResult.Status.ALREADY_IMPORTED,
                            "Repeated restore must not duplicate mixed attachments");
                }
                assertAttachments(target, attachments, true);
            }
            AppPaths legacy = AppPaths.forDataRoot(root.resolve("legacy-restore"));
            LegacyImportService importer = new LegacyImportService(legacy.databasePath().toString(), legacy);
            importer.importWorkbook(backup);
            importer.importWorkbook(backup);
            assertAttachments(legacy, attachments, false);

            Path device = Files.createDirectories(root.resolve("device"));
            var portable = new PortableCopyService(source, distribution(root.resolve("installed")),
                    new DataMutationCoordinator()).create(device, false, ignored -> { });
            require(portable.photoCount() == 2, "Portable creation must retain the PDF and photo database rows");
            new PortableCopyValidator().validateStartup(new PortableAppPaths(portable.portableRoot()));
            assertAttachments(AppPaths.forDataRoot(portable.portableRoot()), attachments, true);
            Path moved = root.resolve("moved-portable");
            Files.move(portable.portableRoot(), moved);
            new PortableCopyValidator().validateStartup(new PortableAppPaths(moved));
            assertAttachments(AppPaths.forDataRoot(moved), attachments, true);
            assertAttachments(source, attachments, true);
            System.out.println("EventAttachmentTransportTest: PASS");
        } finally {
            try (var paths = Files.walk(root)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                    if (Files.isRegularFile(path)) path.toFile().setWritable(true);
                    Files.deleteIfExists(path);
                }
            }
        }
    }

    private static List<Attachment> attachments() throws Exception {
        byte[] pdf;
        try (PDDocument document = new PDDocument(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            document.addPage(new PDPage());
            document.addPage(new PDPage());
            document.getDocumentInformation().setTitle("Ficha clínica original");
            document.save(output);
            pdf = output.toByteArray();
        }
        BufferedImage image = new BufferedImage(3, 2, BufferedImage.TYPE_INT_RGB);
        image.setRGB(1, 1, 0x11aaff);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        require(ImageIO.write(image, "png", output), "PNG writer must be available for the existing-photo fixture");
        return List.of(new Attachment("Ficha clínica.PDF", "application/pdf", pdf),
                new Attachment("Ave existente.png", "image/png", output.toByteArray()));
    }

    private static void createSource(AppPaths paths, List<Attachment> attachments) throws Exception {
        Database.initialize(paths.databasePath().toString());
        MediaPathResolver resolver = new MediaPathResolver(paths);
        try (Connection connection = Database.getConnection(paths.databasePath().toString());
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("INSERT INTO species(stable_key, scientific_name) VALUES('50505050-5050-4050-8050-505050505057', 'Attachment fixture')");
            statement.executeUpdate("INSERT INTO bird(stable_key, ring_number, species_id) VALUES('60606060-6060-4060-8060-606060606067', 'ATTACH-01', 1)");
            statement.executeUpdate("INSERT INTO bird_event(stable_key, bird_id, event_type, event_date) VALUES('70707070-7070-4070-8070-707070707077', 1, 'RINGING', '2026-12-02')");
            try (PreparedStatement insert = connection.prepareStatement("""
                    INSERT INTO event_photo(stable_key, event_id, file_name, file_path, mime_type,
                        content_sha256, content_size, source_reference)
                    VALUES(?, 1, ?, ?, ?, ?, ?, ?)
                    """)) {
                for (int index = 0; index < attachments.size(); index++) {
                    Attachment attachment = attachments.get(index);
                    Path original = paths.eventPhotosDirectory().resolve("fixture/" + attachment.name());
                    Files.createDirectories(original.getParent());
                    Files.write(original, attachment.content());
                    insert.setString(1, "80808080-8080-4080-8080-00000000000" + index);
                    insert.setString(2, attachment.name());
                    insert.setString(3, resolver.toEventReference(PhotoArea.EVENTS, original));
                    insert.setString(4, attachment.mime());
                    insert.setString(5, sha256(attachment.content()));
                    insert.setLong(6, attachment.content().length);
                    insert.setString(7, "ATTACHMENT:" + index);
                    insert.executeUpdate();
                }
            }
        }
    }

    private static void assertAttachments(AppPaths paths, List<Attachment> attachments, boolean storedHash)
            throws Exception {
        MediaPathResolver resolver = new MediaPathResolver(paths);
        int count = 0;
        try (Connection connection = Database.getReadOnlyConnection(paths.databasePath().toString());
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("SELECT file_name, file_path, mime_type, content_sha256, content_size FROM event_photo")) {
            while (rows.next()) {
                String name = rows.getString("file_name");
                Attachment expected = attachments.stream().filter(value -> value.name().equals(name)).findFirst().orElseThrow();
                Path original = resolver.resolveEventPhoto(rows.getString("file_path"));
                byte[] restored = Files.readAllBytes(original);
                require(expected.mime().equals(rows.getString("mime_type")), "Attachment MIME must survive every transport path");
                require(Arrays.equals(expected.content(), restored), "Original attachment bytes must remain intact, rather than a PDF page preview");
                require(original.getFileName().toString().toLowerCase(Locale.ROOT)
                                .endsWith(expected.mime().equals("application/pdf") ? ".pdf" : ".png"),
                        "Restored files must retain an appropriate extension for opening the original");
                if (storedHash) {
                    require(sha256(restored).equals(rows.getString("content_sha256"))
                                    && rows.getLong("content_size") == restored.length,
                            "Current-format restores must retain the original binary identity metadata");
                }
                if (expected.mime().equals("application/pdf")) {
                    try (PDDocument pdf = Loader.loadPDF(restored)) {
                        require(pdf.getNumberOfPages() == 2, "The complete multi-page PDF must survive transport");
                    }
                } else {
                    BufferedImage image = ImageIO.read(original.toFile());
                    require(image != null && image.getWidth() == 3 && image.getHeight() == 2,
                            "Existing images must remain readable after adding PDF support");
                }
                count++;
            }
        }
        require(count == attachments.size(), "Mixed attachments must neither disappear nor duplicate");
    }

    private static InstalledDistribution distribution(Path root) throws Exception {
        Files.createDirectories(root.resolve("libs"));
        Files.createDirectories(root.resolve("runtime/bin"));
        Files.writeString(root.resolve("RingLog.jar"), "packaged-ringlog");
        Files.writeString(root.resolve("RingLog.ico"), "icon");
        Files.writeString(root.resolve("runtime/bin/javaw.exe"), "javaw");
        Files.writeString(root.resolve("runtime/bin/java.exe"), "java");
        Files.writeString(root.resolve("runtime/release"), """
                IMPLEMENTOR="Azul Systems, Inc."
                IMPLEMENTOR_VERSION="Zulu17.42+19-CA"
                JAVA_VERSION="17.0.7"
                OS_ARCH="x86_64"
                OS_NAME="Windows"
                """);
        for (String library : List.of("sqlite-jdbc-test.jar", "ormlite-jdbc-test.jar", "flatlaf-test.jar",
                "poi-ooxml-test.jar", "pdfbox-test.jar", "jackson-core-test.jar", "log4j-api-test.jar", "log4j-core-test.jar")) {
            Files.writeString(root.resolve("libs/" + library), library);
        }
        Files.writeString(root.resolve("distribution.properties"), """
                version=0.0.1
                architecture=x64
                runtime.filename=zulu17.42.19-ca-jre17.0.7-win_x64.zip
                runtime.sha256=8e6d0708ae79742d2652772a91b37b05e014306df1950bfe68c9f88f0fefaf16
                """);
        return new InstalledDistribution(root);
    }

    private static String sha256(byte[] value) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value));
    }

    private record Attachment(String name, String mime, byte[] content) { }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
