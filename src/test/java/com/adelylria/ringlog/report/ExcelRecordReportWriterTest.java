package com.adelylria.ringlog.report;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.adelylria.ringlog.model.EventType;
import com.adelylria.ringlog.model.view.BirdEventDetail;
import com.adelylria.ringlog.model.view.BirdEventReportRow;
import org.apache.poi.openxml4j.util.ZipSecureFile;
import org.apache.poi.ss.usermodel.WorkbookFactory;

public final class ExcelRecordReportWriterTest {
    private ExcelRecordReportWriterTest() { }

    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("ringlog-streamed-report-");
        Set<Path> before = temporarySheets();
        double ratio = ZipSecureFile.getMinInflateRatio();
        try {
            String text = "  á 🦜\tsegunda\r\nlínea\u0000 _x0000_ _x0041_ \u0001\uffff\ud800  ";
            Path workbookFile = root.resolve("streamed.xlsx");
            var rows = Collections.nCopies(260, record(text));
            new ExcelRecordReportWriter().write(workbookFile, rows, List.of(), LocalDateTime.now());
            ExcelRecordReportWriter.validate(workbookFile, rows.size());
            try (var workbook = WorkbookFactory.create(workbookFile.toFile(), null, true)) {
                var sheet = workbook.getSheet("Registros");
                var columns = new HashMap<String, Integer>();
                for (var cell : sheet.getRow(3)) columns.put(cell.getStringCellValue(), cell.getColumnIndex());
                require(sheet.getLastRowNum() == 263, "Rows beyond the streaming window must remain present");
                require(text.equals(sheet.getRow(4).getCell(columns.get("Observaciones")).getStringCellValue())
                                && text.equals(sheet.getRow(263).getCell(columns.get("Observaciones")).getStringCellValue()),
                        "Inline text must preserve whitespace, Unicode, controls and literal SpreadsheetML escapes");
                require(sheet.getPaneInformation() != null && sheet.getPaneInformation().isFreezePane()
                                && sheet.getRepeatingRows() != null && sheet.getPrintSetup().getLandscape()
                                && sheet.getColumnWidth(0) > 0,
                        "Streaming must retain freeze panes, print layout and column widths");
                require(((org.apache.poi.xssf.usermodel.XSSFSheet) sheet).getCTWorksheet().isSetAutoFilter(),
                        "Streaming must retain the filter range");
            }
            try {
                ExcelRecordReportWriter.validate(workbookFile, rows.size() - 1);
                throw new AssertionError("Incorrect record counts must fail validation");
            } catch (RecordReportException expected) { }

            Path repeated = root.resolve("repeated.xlsx");
            String controls = "\u0000".repeat(20_000);
            new ExcelRecordReportWriter().write(repeated, Collections.nCopies(129, record(controls)),
                    List.of(), LocalDateTime.now());
            ExcelRecordReportWriter.validate(repeated, 129);
            try (var workbook = WorkbookFactory.create(repeated.toFile(), null, true)) {
                var header = workbook.getSheet("Registros").getRow(3);
                int notesColumn = -1;
                for (var cell : header) if ("Observaciones".equals(cell.getStringCellValue())) notesColumn = cell.getColumnIndex();
                require(controls.equals(workbook.getSheet("Registros").getRow(132).getCell(notesColumn).getStringCellValue()),
                        "Repeated control escapes must remain readable with normal ZIP protection");
            }
            Path directory = Files.createDirectory(root.resolve("not-a-file"));
            try {
                new ExcelRecordReportWriter().write(directory, rows, List.of(), LocalDateTime.now());
                throw new AssertionError("Writing to a directory must fail");
            } catch (IOException expected) { }
            require(ZipSecureFile.getMinInflateRatio() == ratio, "ZIP inflation protection must remain unchanged");
            Set<Path> leaked = temporarySheets();
            leaked.removeAll(before);
            require(leaked.isEmpty(), "Successful and failed exports must close and remove streaming temporary files");
            System.out.println("ExcelRecordReportWriterTest: PASS");
        } finally {
            try (var paths = Files.walk(root)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
            }
        }
    }

    private static BirdEventReportRow record(String observations) {
        return BirdEventReportRow.fromDetail(new BirdEventDetail(
                1, 1, "XLSX-01", "Turdus merula", EventType.RINGING, "2026-11-28", "12:00",
                "Lugar", "Localidad", null, null, "M", "3", 1, 2, "AR", "B0",
                null, null, null, "GOOD", null, 73.8, 49.6, 18.7, 17.5,
                "0%", "Nula", "Templado", "Nulo", 39.75, 2.8, observations,
                false, null, null, List.of(), 1, 1L, null, null, 22
        ));
    }

    private static Set<Path> temporarySheets() throws IOException {
        Set<Path> result = new HashSet<>();
        Path folder = Path.of(System.getProperty("java.io.tmpdir")).resolve("poifiles");
        if (Files.isDirectory(folder)) {
            try (var files = Files.walk(folder)) {
                files.filter(Files::isRegularFile)
                        .filter(path -> path.getFileName().toString().startsWith("poi-sxssf-sheet"))
                        .forEach(result::add);
            }
        }
        return result;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
