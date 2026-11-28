package com.adelylria.ringlog.report;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

import com.adelylria.ringlog.model.view.BirdEventReportRow;
import com.adelylria.ringlog.report.RecordReportException.Stage;

public final class RecordReportService {

    private static final int[] PUBLISH_RETRY_DELAYS_MS = {100, 250};

    private final Clock clock;
    private final Consumer<Path> beforePublish;

    public RecordReportService() {
        this(Clock.systemDefaultZone(), ignored -> { });
    }

    public RecordReportService(Clock clock) {
        this(clock, ignored -> { });
    }

    RecordReportService(Clock clock, Consumer<Path> beforePublish) {
        this.clock = Objects.requireNonNull(clock, "clock");
        this.beforePublish = Objects.requireNonNull(beforePublish, "beforePublish");
    }

    public RecordReportResult export(
            RecordReportFormat format,
            Path destination,
            List<BirdEventReportRow> records,
            List<String> activeFilters
    ) throws RecordReportException {
        return export(format, destination, records, activeFilters, true);
    }

    public RecordReportResult export(
            RecordReportFormat format,
            Path destination,
            List<BirdEventReportRow> records,
            List<String> activeFilters,
            boolean replacementApproved
    ) throws RecordReportException {
        validate(format, destination, records);
        List<BirdEventReportRow> snapshot = List.copyOf(records);
        List<String> filters = activeFilters == null
                ? List.of()
                : activeFilters.stream()
                        .filter(Objects::nonNull)
                        .map(String::trim)
                        .filter(value -> !value.isBlank())
                        .toList();
        Path output = format.pathFor(destination.toAbsolutePath().normalize());
        Path parent = output.getParent();
        Path temporary = null;
        Stage stage = Stage.PREPARE_DESTINATION;
        try {
            if (Files.isDirectory(output, LinkOption.NOFOLLOW_LINKS)) {
                throw new RecordReportException(
                        "El nombre elegido corresponde a una carpeta. Elige un nombre de archivo.",
                        null, stage
                );
            }
            DestinationState initialDestination = DestinationState.read(output);
            if (initialDestination.exists() && !replacementApproved) {
                throw new RecordReportException(
                        "Ya existe un archivo con ese nombre. Elige otro destino.",
                        null, stage
                );
            }
            Files.createDirectories(parent);
            temporary = Files.createTempFile(parent, ".ringlog-report-", ".tmp");
            LocalDateTime generatedAt = LocalDateTime.now(clock);
            stage = Stage.WRITE;
            switch (format) {
                case EXCEL -> new ExcelRecordReportWriter().write(
                        temporary,
                        snapshot,
                        filters,
                        generatedAt
                );
                case PDF -> new PdfRecordReportWriter().write(
                        temporary,
                        snapshot,
                        filters,
                        generatedAt
                );
            }
            stage = Stage.VALIDATE;
            validateOutput(format, temporary, snapshot.size());
            stage = Stage.PUBLISH;
            beforePublish.accept(output);
            publish(temporary, output, initialDestination);
            temporary = null;
            return new RecordReportResult(output, snapshot.size(), format);
        } catch (RecordReportException exception) {
            throw exception;
        } catch (AccessDeniedException exception) {
            throw new RecordReportException(accessDeniedMessage(stage), exception, stage);
        } catch (FileAlreadyExistsException exception) {
            String message = stage == Stage.PUBLISH
                    ? "Ya existe un archivo con ese nombre. Elige otro destino."
                    : "No se pudo preparar la carpeta elegida. Elige otro destino.";
            throw new RecordReportException(message, exception, stage);
        } catch (AtomicMoveNotSupportedException exception) {
            throw new RecordReportException(
                    "La carpeta elegida no permite sustituir el informe de forma segura. "
                            + "Guárdalo con otro nombre o en otra carpeta.", exception, stage
            );
        } catch (IOException | RuntimeException exception) {
            throw new RecordReportException(
                    exception.getMessage() == null || exception.getMessage().isBlank()
                            ? "No se pudo crear el informe."
                            : "No se pudo crear el informe: " + exception.getMessage(),
                    exception
            );
        } finally {
            if (temporary != null) {
                try {
                    Files.deleteIfExists(temporary);
                } catch (IOException ignored) {
                    // Keep the original error, which is more useful to the user.
                }
            }
        }
    }

    private static String accessDeniedMessage(Stage stage) {
        return switch (stage) {
            case PREPARE_DESTINATION -> "El sistema denegó el acceso al preparar el destino. "
                    + "Elige otro nombre o una carpeta con permiso de escritura.";
            case WRITE -> "El sistema denegó el acceso al escribir el informe. "
                    + "Prueba en otra carpeta.";
            case VALIDATE -> "El sistema denegó el acceso al comprobar el informe generado. "
                    + "Prueba en otra carpeta.";
            case PUBLISH -> "El sistema impidió guardar el archivo definitivo. "
                    + "Si ya existe y está abierto, ciérralo o elige otro nombre.";
        };
    }

    private static void validate(
            RecordReportFormat format,
            Path destination,
            List<BirdEventReportRow> records
    ) throws RecordReportException {
        if (format == null) {
            throw new RecordReportException("Selecciona el formato del informe.");
        }
        if (destination == null || destination.getFileName() == null) {
            throw new RecordReportException("Selecciona dónde guardar el informe.");
        }
        if (records == null || records.isEmpty()) {
            throw new RecordReportException(
                    "No hay registros con los filtros actuales para exportar."
            );
        }
        if (records.size() > format.maximumRecords()) {
            throw new RecordReportException(
                    "El formato " + format + " admite un máximo seguro de "
                            + format.maximumRecords() + " registros."
            );
        }
        if (records.stream().anyMatch(Objects::isNull)) {
            throw new RecordReportException(
                    "Hay un registro que ya no está disponible. Actualiza el diario."
            );
        }
    }

    private static void validateOutput(
            RecordReportFormat format,
            Path output,
            int expectedRecords
    ) throws IOException, RecordReportException {
        switch (format) {
            case EXCEL -> ExcelRecordReportWriter.validate(output, expectedRecords);
            case PDF -> PdfRecordReportWriter.validate(output, expectedRecords);
        }
    }

    private static void publish(Path source, Path destination, DestinationState initial)
            throws IOException, RecordReportException {
        for (int attempt = 0; ; attempt++) {
            if (!initial.equals(DestinationState.read(destination))) {
                throw new RecordReportException(
                        "El archivo de destino ha cambiado durante la exportación. No se ha sustituido.",
                        null, Stage.PUBLISH
                );
            }
            try {
                if (initial.exists()) {
                    Files.move(source, destination, StandardCopyOption.ATOMIC_MOVE,
                            StandardCopyOption.REPLACE_EXISTING);
                } else {
                    // ATOMIC_MOVE can replace a file even when REPLACE_EXISTING is absent.
                    Files.move(source, destination);
                }
                return;
            } catch (AccessDeniedException exception) {
                if (attempt == PUBLISH_RETRY_DELAYS_MS.length) throw exception;
                try {
                    Thread.sleep(PUBLISH_RETRY_DELAYS_MS[attempt]);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Se ha interrumpido el guardado del informe.", interrupted);
                }
            }
        }
    }

    private record DestinationState(
            boolean exists,
            boolean regularFile,
            long size,
            FileTime modified,
            Object fileKey
    ) {

        private static DestinationState read(Path path) throws IOException {
            try {
                BasicFileAttributes attributes = Files.readAttributes(
                        path,
                        BasicFileAttributes.class,
                        LinkOption.NOFOLLOW_LINKS
                );
                return new DestinationState(
                        true,
                        attributes.isRegularFile(),
                        attributes.size(),
                        attributes.lastModifiedTime(),
                        attributes.fileKey()
                );
            } catch (NoSuchFileException exception) {
                return new DestinationState(false, false, 0, null, null);
            }
        }
    }
}
