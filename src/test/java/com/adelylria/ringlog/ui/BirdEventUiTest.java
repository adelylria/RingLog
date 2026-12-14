package com.adelylria.ringlog.ui;

import java.awt.Component;
import java.awt.Container;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.imageio.ImageIO;

import com.adelylria.ringlog.database.Database;
import com.adelylria.ringlog.importexport.service.ConflictResolutionService;
import com.adelylria.ringlog.importexport.service.ResolutionRequest;
import com.adelylria.ringlog.model.BirdStatuses;
import com.adelylria.ringlog.model.EventType;
import com.adelylria.ringlog.model.view.BirdEventDetail;
import com.adelylria.ringlog.model.view.BirdEventTimelineItem;
import com.adelylria.ringlog.repository.BirdEventRepository;
import com.adelylria.ringlog.repository.CatalogRepository;
import com.adelylria.ringlog.report.RecordReportFormat;
import com.adelylria.ringlog.report.RecordReportSelection;
import com.adelylria.ringlog.storage.AppPaths;
import com.adelylria.ringlog.storage.MediaPathResolver;
import com.adelylria.ringlog.storage.PhotoArea;
import com.adelylria.ringlog.ui.components.BirdEventCard;
import com.adelylria.ringlog.ui.components.CalendarDatePicker;
import com.adelylria.ringlog.ui.components.EmptyStatePanel;
import com.adelylria.ringlog.ui.components.DetailSection;
import com.adelylria.ringlog.ui.components.EventPhotoGallery;
import com.adelylria.ringlog.ui.components.Sidebar;
import com.adelylria.ringlog.ui.panels.CaptureListPanel;
import com.adelylria.ringlog.ui.panels.CaptureDetailPanel;
import com.adelylria.ringlog.ui.panels.CapturePanel;

public final class BirdEventUiTest {

    private BirdEventUiTest() {
    }

    public static void sidebarUsesNaturalEventLanguage() {
        Sidebar sidebar = new Sidebar(ignored -> { });
        List<String> buttons = descendants(sidebar, JButton.class).stream()
                .map(JButton::getText)
                .toList();

        require(buttons.contains("Nuevo registro"),
                "The primary action should use natural event language");
        require(buttons.contains("Registros"),
                "The archive should include every event type");
    }

    public static void diaryCardMakesTheEventTypeVisible() {
        BirdEventCard card = new BirdEventCard(
                new BirdEventTimelineItem(
                        1L,
                        2L,
                        "V25943",
                        EventType.CONTROL,
                        "2025-12-20",
                        "17:25:00",
                        "TURDUS PHILOMELOS",
                        "ELS RAFALS",
                        "Control de prueba",
                        "GOOD",
                        null
                ),
                ignored -> { }
        );
        List<String> labels = descendants(card, JLabel.class).stream()
                .map(JLabel::getText)
                .toList();

        require(labels.contains("Control"),
                "Each diary card should identify its event type");
        require(labels.stream().noneMatch(label -> label.startsWith("Historia de la anilla")),
                "A single event should not add a redundant journey summary");
    }

    public static void diaryCardShowsTheWholeJourneyWithoutReplacingCurrentType() {
        BirdEventCard card = new BirdEventCard(
                new BirdEventTimelineItem(
                        1L,
                        2L,
                        "V25943",
                        EventType.RECOVERY,
                        "2026-03-01",
                        "17:25:00",
                        "TURDUS PHILOMELOS",
                        "Mallorca",
                        "Recuperación de prueba",
                        "GOOD",
                        "example.pdf",
                        "OK",
                        List.of(
                                EventType.RINGING,
                                EventType.CONTROL,
                                EventType.AUTOCONTROL,
                                EventType.RECOVERY
                        )
                ),
                ignored -> { }
        );
        List<String> labels = descendants(card, JLabel.class).stream()
                .map(JLabel::getText)
                .toList();

        require(labels.contains("Recuperación"),
                "The card's own event type must remain the primary state");
        require(labels.containsAll(List.of("Anillamiento", "Control", "Autocontrol", "Recuperación")),
                "The preview should expose every phase as a visible chip");
        List<JLabel> journeyChips = descendants(card, JLabel.class).stream()
                .filter(label -> label.getName() != null
                        && label.getName().startsWith("birdJourney-"))
                .toList();
        require(journeyChips.size() == 4,
                "Each event type should have its own chip");
        card.setSize(700, card.getPreferredSize().height);
        descendants(card, Container.class).forEach(Container::doLayout);
        for (JLabel chip : journeyChips) {
            require(chip.getVisibleRect().getSize().equals(chip.getPreferredSize()),
                    "All event types should fit beside a thumbnail on a narrow screen: " + chip.getText());
        }
        require(journeyChips.stream()
                        .map(JLabel::getForeground)
                        .distinct()
                        .count() == 1
                        && journeyChips.stream()
                        .map(Object::getClass)
                        .distinct()
                        .count() == 1,
                "Every recorded phase should use the same quiet chip treatment");
    }

    public static void diaryCardUsesNaturalEmptyCopy() {
        BirdEventCard card = new BirdEventCard(
                new BirdEventTimelineItem(
                        1L,
                        2L,
                        "V25943",
                        EventType.RINGING,
                        "2025-12-20",
                        "17:25:00",
                        "TURDUS PHILOMELOS",
                        "ELS RAFALS",
                        null,
                        null,
                        null
                ),
                ignored -> { }
        );
        List<String> labels = descendants(card, JLabel.class).stream()
                .map(JLabel::getText)
                .toList();

        require(labels.contains("Sin notas de campo"),
                "Missing observations should read naturally in the diary");
        require(!labels.contains("—"),
                "Missing conditions should not create an unexplained badge");
    }

    public static void eventFormUsesSchemaFieldsInsteadOfEventCoordinates() {
        CapturePanel panel = new CapturePanel(
                new BirdEventRepository("unused.db"),
                new CatalogRepository("unused.db"),
                ignored -> { },
                () -> { }
        );
        List<String> labels = descendants(panel, JLabel.class).stream()
                .map(JLabel::getText)
                .toList();

        require(labels.contains("Edad") && !labels.contains("Código de edad EURING"),
                "The form should use the concise Edad label for the existing EURING field");
        require(labels.contains("Estado") && !labels.contains("Estado oficial (código)"),
                "The bird-state selector should use the concise Estado label");
        require(!labels.contains("Latitud") && !labels.contains("Longitud"),
                "Coordinates belong to places, not events");
        JComboBox<?> types = descendants(panel, JComboBox.class).stream()
                .filter(combo -> containsItem(combo, EventType.RINGING)).findFirst().orElseThrow();
        require(types.getSelectedItem() == EventType.RINGING
                        && types.getItemAt(1) == EventType.CONTROL
                        && types.getItemAt(2) == EventType.AUTOCONTROL
                        && types.getItemAt(3) == EventType.RECOVERY,
                "Offer Autocontrol after Control and keep Anillamiento as the default");
    }

    public static void emptyDiaryOffersANewRecord() {
        EmptyStatePanel empty = new EmptyStatePanel(
                "Sin registros",
                "Todavía no hay entradas",
                () -> { }
        );
        List<String> buttons = descendants(empty, JButton.class).stream()
                .map(JButton::getText)
                .toList();

        require(buttons.contains("Crear un registro"),
                "Empty diary actions should not use obsolete capture wording");
    }

    public static void longDiaryCanBeRevealedProgressively() {
        CaptureListPanel panel = new CaptureListPanel(
                new BirdEventRepository("unused.db"),
                ignored -> { },
                () -> { }
        );
        List<String> buttons = descendants(panel, JButton.class).stream()
                .map(JButton::getText)
                .toList();

        require(buttons.contains("Mostrar más"),
                "A long diary should not build every card before becoming usable");
    }

    public static void activeTypeFilterShowsMoreThanTheDefaultPage()
            throws Exception {
        CaptureListPanel panel = populatedDiary();
        JComboBox<?> typeFilter = onEdt(() -> descendants(panel, JComboBox.class)
                .stream()
                .filter(combo -> containsItem(combo, EventType.CONTROL))
                .findFirst()
                .orElseThrow());

        SwingUtilities.invokeAndWait(
                () -> typeFilter.setSelectedItem(EventType.CONTROL)
        );

        waitForCardCount(panel, 75);
    }

    public static void placeAndDateFiltersUseTheWholeLoadedDiary()
            throws Exception {
        CaptureListPanel panel = populatedDiary();
        JComboBox<?> placeFilter = onEdt(() -> descendants(panel, JComboBox.class)
                .stream()
                .filter(combo -> containsItem(combo, "CUIXAC"))
                .findFirst()
                .orElse(null));
        require(placeFilter != null,
                "The archive should offer an explicit place filter");

        SwingUtilities.invokeAndWait(
                () -> placeFilter.setSelectedItem("CUIXAC")
        );
        waitForCardCount(panel, 75);

        JTextField search = onEdt(() -> descendants(panel, JTextField.class)
                .get(0));
        SwingUtilities.invokeAndWait(() -> search.setText("2025-01-03"));
        waitForCardCount(panel, 75);
    }

    public static void archiveAlternatesDayMonthAndYearFilters()
            throws Exception {
        CaptureListPanel panel = populatedDiary();
        JComboBox<?> dateMode = onEdt(() -> descendants(panel, JComboBox.class)
                .stream()
                .filter(combo -> "dateFilterMode".equals(combo.getName()))
                .findFirst()
                .orElse(null));
        JComboBox<?> datePeriod = onEdt(() -> descendants(panel, JComboBox.class)
                .stream()
                .filter(combo -> "dateFilterPeriod".equals(combo.getName()))
                .findFirst()
                .orElse(null));
        CalendarDatePicker dayPicker = onEdt(() -> descendants(
                panel,
                CalendarDatePicker.class
        ).stream().findFirst().orElse(null));
        require(dateMode != null && datePeriod != null && dayPicker != null,
                "The archive should offer a day, month and year date filter");

        selectComboLabel(dateMode, "Día");
        SwingUtilities.invokeAndWait(() -> {
            require(dayPicker.isVisible(),
                    "Day mode should replace the long list with a calendar");
            require(!datePeriod.isVisible(),
                    "The old day dropdown should stay hidden");
            dayPicker.setSelectedDate(LocalDate.of(2026, 2, 9));
        });
        waitForCardCount(panel, 20);

        selectComboLabel(dateMode, "Mes");
        require(onEdt(() -> !dayPicker.isVisible() && datePeriod.isVisible()),
                "Month mode should keep its concise period dropdown");
        selectComboLabel(datePeriod, "feb 2026");
        waitForCardCount(panel, 30);

        selectComboLabel(dateMode, "Año");
        selectComboLabel(datePeriod, "2026");
        waitForCardCount(panel, 75);
    }

    public static void archiveCanOrderRecordsByDateInBothDirections()
            throws Exception {
        CaptureListPanel panel = populatedDiary();
        JComboBox<?> order = onEdt(() -> descendants(panel, JComboBox.class)
                .stream()
                .filter(combo -> "dateSortOrder".equals(combo.getName()))
                .findFirst()
                .orElse(null));
        require(order != null
                        && containsItemLabel(order, "Más recientes primero")
                        && containsItemLabel(order, "Más antiguos primero"),
                "The archive should offer both date-order directions");

        waitForFirstVisibleRing(panel, "V25030");
        selectComboLabel(order, "Más antiguos primero");
        waitForFirstVisibleRing(panel, "V25075");
    }

    public static void exportUsesEveryFilteredRecordNotOnlyVisibleCards()
            throws Exception {
        List<BirdEventTimelineItem> events = new ArrayList<>();
        for (int index = 0; index < 150; index++) {
            boolean control = index < 135;
            events.add(new BirdEventTimelineItem(
                    index + 1L,
                    index + 1L,
                    "V" + (30000 + index),
                    control ? EventType.CONTROL : EventType.AUTOCONTROL,
                    "2026-08-24",
                    "10:30:00",
                    "TURDUS PHILOMELOS",
                    "ELS RAFALS",
                    null,
                    null,
                    null
            ));
        }
        BirdEventRepository repository = new BirdEventRepository("unused.db") {
            @Override
            public List<BirdEventTimelineItem> findTimeline() {
                return events;
            }
        };
        AtomicReference<RecordReportFormat> exportedFormat = new AtomicReference<>();
        AtomicReference<RecordReportSelection> exportedSelection = new AtomicReference<>();
        CaptureListPanel panel = onEdt(() -> new CaptureListPanel(
                repository,
                ignored -> { },
                () -> { },
                (format, selection) -> {
                    exportedFormat.set(format);
                    exportedSelection.set(selection);
                }
        ));
        SwingUtilities.invokeAndWait(panel::refresh);
        waitForCardCount(panel, 30);

        JComboBox<?> typeFilter = onEdt(() -> descendants(panel, JComboBox.class)
                .stream()
                .filter(combo -> containsItem(combo, EventType.CONTROL))
                .findFirst()
                .orElseThrow());
        SwingUtilities.invokeAndWait(
                () -> typeFilter.setSelectedItem(EventType.CONTROL)
        );
        waitForCardCount(panel, 100);

        JButton export = onEdt(() -> descendants(panel, JButton.class).stream()
                .filter(button -> "exportRecords".equals(button.getName()))
                .findFirst()
                .orElse(null));
        require(export != null, "The archive should offer one clear export action");
        JPopupMenu menu = onEdt(export::getComponentPopupMenu);
        require(menu != null, "The export action should offer both file formats");
        JMenuItem excel = onEdt(() -> java.util.Arrays.stream(menu.getComponents())
                .filter(JMenuItem.class::isInstance)
                .map(JMenuItem.class::cast)
                .filter(item -> "Excel (.xlsx)".equals(item.getText()))
                .findFirst()
                .orElse(null));
        require(excel != null, "The export menu should include Excel");
        SwingUtilities.invokeAndWait(excel::doClick);

        require(exportedFormat.get() == RecordReportFormat.EXCEL,
                "The selected export format should reach the export workflow");
        require(exportedSelection.get() != null
                        && exportedSelection.get().eventIds().size() == 135,
                "Export must include all matches, not only the first 100 cards");
        require(exportedSelection.get().eventIds().get(0) == 1L
                        && exportedSelection.get().eventIds().get(
                        exportedSelection.get().eventIds().size() - 1) == 135L,
                "The filtered selection should preserve the diary order");
        require(exportedSelection.get().activeFilters().contains("Tipo: Control"),
                "The report should explain the active filter");
        selectComboLabel(typeFilter, "Autocontrol");
        waitForCardCount(panel, 15);
        SwingUtilities.invokeAndWait(excel::doClick);
        require(exportedSelection.get().eventIds().size() == 15
                        && exportedSelection.get().eventIds().get(0) == 136L
                        && exportedSelection.get().activeFilters().contains("Tipo: Autocontrol"),
                "Selecting Autocontrol must exclude ordinary controls from the list and export");
    }

    public static void calendarExplainsDaysWithoutMatchingEntries()
            throws Exception {
        CaptureListPanel panel = populatedDiary();
        JComboBox<?> dateMode = onEdt(() -> descendants(panel, JComboBox.class)
                .stream()
                .filter(combo -> "dateFilterMode".equals(combo.getName()))
                .findFirst()
                .orElseThrow());
        CalendarDatePicker dayPicker = onEdt(() -> descendants(
                panel,
                CalendarDatePicker.class
        ).stream().findFirst().orElseThrow());

        selectComboLabel(dateMode, "Día");
        SwingUtilities.invokeAndWait(() -> dayPicker.setSelectedDate(
                LocalDate.of(2030, 1, 1)
        ));
        waitForCardCount(panel, 0);

        List<String> labels = onEdt(() -> descendants(panel, JLabel.class)
                .stream()
                .map(JLabel::getText)
                .toList());
        require(labels.contains("No hay registros con estos filtros"),
                "An empty calendar day should be explained as a filter result");
    }

    public static void exactRingSearchSeparatesItsHistoryFromNoteMentions()
            throws Exception {
        List<BirdEventTimelineItem> events = List.of(
                timelineEvent(
                        3L, 8L, "V33923", EventType.RINGING,
                        "2025-02-01", "Una jornada compartida con la anilla V33924"
                ),
                timelineEvent(
                        2L, 7L, "V33924", EventType.RECOVERY,
                        "2025-01-12", "Recuperación comunicada"
                ),
                timelineEvent(
                        1L, 7L, "V33924", EventType.RINGING,
                        "2024-12-28", "Anillamiento inicial"
                )
        );
        BirdEventRepository repository = new BirdEventRepository("unused.db") {
            @Override
            public List<BirdEventTimelineItem> findTimeline() {
                return events;
            }
        };
        CaptureListPanel panel = onEdt(() -> new CaptureListPanel(
                repository, ignored -> { }, () -> { }
        ));
        SwingUtilities.invokeAndWait(panel::refresh);
        waitForCardCount(panel, 3);

        JTextField search = onEdt(() -> descendants(panel, JTextField.class).get(0));
        SwingUtilities.invokeAndWait(() -> search.setText("V33924"));
        waitForLabel(panel, "2 registros de V33924 · 1 mención en notas");

        List<BirdEventCard> cards = onEdt(() -> descendants(
                panel, BirdEventCard.class
        ));
        require(cards.size() == 3,
                "Searching a ring should retain related note mentions");
        require(cards.get(0).getAccessibleContext().getAccessibleName().endsWith(" · V33924")
                        && cards.get(1).getAccessibleContext().getAccessibleName()
                        .endsWith(" · V33924")
                        && cards.get(2).getAccessibleContext().getAccessibleName()
                        .endsWith(" · V33923"),
                "Exact ring records should appear before incidental note mentions");
    }

    public static void detailShowsEveryFieldAndOffersIntegratedEditing() throws Exception {
        String longNotes = "1 de 5. Capturas: Cinco zorzales comunes anillados. "
                + "(V33907, V33908, V33909, V33910, V33911) Aranzadi-Sansebastián. "
                + "Así como los capturados durante la jornada anterior.\n"
                + "La segunda línea también debe conservarse completa y legible.";
        BirdEventDetail detail = new BirdEventDetail(
                1L,
                2L,
                "V25943",
                "TURDUS PHILOMELOS",
                EventType.RINGING,
                "2026-02-09",
                "10:30:00",
                "ELS RAFALS",
                "POLLENSA",
                null,
                null,
                "U",
                "4",
                2,
                2,
                null,
                "B0",
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                71.0,
                null,
                null,
                null,
                null,
                39.8502,
                2.9850,
                longNotes,
                false,
                List.of()
        );
        BirdEventRepository repository = new BirdEventRepository("unused.db") {
            @Override
            public Optional<BirdEventDetail> findDetail(long eventId) {
                return Optional.of(detail);
            }

            @Override
            public List<BirdEventTimelineItem> findEventsByBird(long birdId) {
                return List.of(timelineEvent(
                        detail.id(), detail.birdId(), detail.ringNumber(),
                        detail.eventType(), detail.eventDate(), detail.observations()
                ));
            }
        };
        AtomicReference<BirdEventDetail> editRequest = new AtomicReference<>();
        CaptureDetailPanel panel = onEdt(() -> new CaptureDetailPanel(
                repository,
                () -> { },
                editRequest::set
        ));
        SwingUtilities.invokeAndWait(() -> panel.setEventId(1L));
        waitForLabel(panel, "Anilla V25943 · 1 registro");

        List<JLabel> labels = onEdt(() -> descendants(panel, JLabel.class));
        require(labels.stream().noneMatch(label ->
                        "Anillamiento · —".equals(label.getText())),
                "The detail identity should not append an unknown status");
        require(labels.stream().noneMatch(label ->
                        "PillLabel".equals(label.getClass().getSimpleName())
                                && "—".equals(label.getText())),
                "The detail identity should not render an empty condition badge");
        List<String> texts = labels.stream().map(JLabel::getText).toList();
        require(texts.contains("Código de estado") && texts.contains("Reproducción"),
                "The complete bird card must keep fields whose values are missing");
        require(texts.contains("Ala") && texts.contains("Tarso")
                        && !texts.contains("Torso") && texts.contains("Nubes"),
                "Measurements and weather must remain visible when empty");
        require(texts.contains("Código de estado") && texts.contains("B0"),
                "The bird card should make the official status code explicit");
        JTextArea statusDescription = onEdt(() -> descendants(panel, JTextArea.class).stream()
                .filter(area -> "birdStatusDescription".equals(area.getName()))
                .findFirst()
                .orElse(null));
        require(statusDescription != null
                        && "Aparentemente en buenas condiciones".equals(
                                statusDescription.getText())
                        && statusDescription.getLineWrap(),
                "The complete status meaning should remain readable without being cut off");
        require(texts.contains("Notas de campo")
                        && !texts.contains("Archivo y revisión")
                        && texts.contains("Sin fotos ni PDF"),
                "Notes and the photo gallery must remain visible without a redundant archive/review section");
        require(texts.contains("Edad") && texts.contains("Seguimiento"),
                "The complete detail should group measurements and follow-up data clearly");
        require(onEdt(() -> descendants(panel, com.adelylria.ringlog.ui.components.DetailSection.class)
                        .stream().anyMatch(section -> descendants(section, JLabel.class).stream()
                                .anyMatch(label -> "El ave".equals(label.getText()))
                                && !descendants(section, com.adelylria.ringlog.ui.components.EventPhotoGallery.class).isEmpty())),
                "The photo gallery must be embedded in El ave, not in a separate gallery above the record");
        require(descendants(panel, JButton.class).stream().anyMatch(button ->
                        "© OpenStreetMap contributors".equals(button.getText())),
                "A georeferenced record should keep attribution inside its compact map");
        require(!texts.contains("Ubicación en el mapa")
                        && !texts.contains("Vista del lugar guardado en este registro."),
                "The map should not repeat explanatory copy that is already understood");
        JPanel loadedMap = onEdt(() -> descendants(panel, JPanel.class).stream()
                .filter(candidate -> "loadedLocationMap".equals(candidate.getName()))
                .findFirst()
                .orElse(null));
        require(loadedMap != null,
                "The georeferenced detail should show its map without an extra step");
        JPanel mapCanvas = onEdt(() -> descendants(panel, JPanel.class).stream()
                .filter(candidate -> "openStreetMapCanvas".equals(candidate.getName()))
                .findFirst()
                .orElse(null));
        require(mapCanvas != null
                        && mapCanvas.getMouseMotionListeners().length > 0
                        && mapCanvas.getMouseWheelListeners().length > 0,
                "The embedded map should support dragging and wheel zoom like a web map");
        require(descendants(panel, JButton.class).stream().noneMatch(button ->
                        "−".equals(button.getText())
                                || "+".equals(button.getText())
                                || "Abrir en OpenStreetMap".equals(button.getText())),
                "The map should not need separate zoom or external-map buttons");
        JTextArea notes = onEdt(() -> descendants(panel, JTextArea.class).stream()
                .filter(area -> "fieldNotesText".equals(area.getName()))
                .findFirst()
                .orElse(null));
        require(notes != null,
                "Long field notes should use a wrapping text component");
        require(longNotes.equals(notes.getText()),
                "The detail must preserve the complete field notes");
        require(notes.getLineWrap() && notes.getWrapStyleWord() && !notes.isEditable(),
                "Field notes should wrap by words without becoming editable in the detail view");
        int wideHeight = onEdt(() -> {
            notes.setSize(720, Short.MAX_VALUE);
            return notes.getPreferredSize().height;
        });
        int narrowHeight = onEdt(() -> {
            notes.setSize(260, Short.MAX_VALUE);
            return notes.getPreferredSize().height;
        });
        require(narrowHeight > wideHeight,
                "The notes block should grow vertically instead of clipping long text");

        JButton edit = onEdt(() -> descendants(panel, JButton.class).stream()
                .filter(button -> "Editar este registro".equals(button.getText()))
                .findFirst()
                .orElseThrow());
        SwingUtilities.invokeAndWait(edit::doClick);
        require(editRequest.get() == detail,
                "Editing must stay inside RingLog and reuse the loaded entry");
    }

    public static void detailConnectsAndNavigatesEveryEventOfTheSameBird()
            throws Exception {
        BirdEventDetail ringing = historyDetail(
                41L, EventType.RINGING, "2024-12-28", "ELS RAFALS"
        );
        BirdEventDetail recovery = historyDetail(
                42L, EventType.RECOVERY, "2025-01-12", "AL SUR DE FRANCIA"
        );
        List<BirdEventTimelineItem> history = List.of(
                timelineEvent(
                        recovery.id(), recovery.birdId(), recovery.ringNumber(),
                        recovery.eventType(), recovery.eventDate(), recovery.observations()
                ),
                timelineEvent(
                        ringing.id(), ringing.birdId(), ringing.ringNumber(),
                        ringing.eventType(), ringing.eventDate(), ringing.observations()
                )
        );
        BirdEventRepository repository = new BirdEventRepository("unused.db") {
            @Override
            public Optional<BirdEventDetail> findDetail(long eventId) {
                return Optional.of(eventId == recovery.id() ? recovery : ringing);
            }

            @Override
            public List<BirdEventTimelineItem> findEventsByBird(long birdId) {
                require(birdId == ringing.birdId(),
                        "History must be loaded by stable bird identity, not note text");
                return history;
            }
        };
        AtomicReference<BirdEventDetail> editRequest = new AtomicReference<>();
        CaptureDetailPanel panel = onEdt(() -> new CaptureDetailPanel(
                repository, () -> { }, editRequest::set
        ));

        SwingUtilities.invokeAndWait(() -> panel.setEventId(ringing.id()));
        waitForLabel(panel, "Anilla V33924 · 2 registros");
        waitForLabel(panel, "Anillamiento · 28 dic 2024");
        List<JButton> historyButtons = onEdt(() -> descendants(
                panel, JButton.class
        ).stream().filter(button -> button.getName() != null
                && button.getName().startsWith("historyEvent-")).toList());
        require(historyButtons.size() == 2
                        && "historyEvent-41".equals(historyButtons.get(0).getName())
                        && "historyEvent-42".equals(historyButtons.get(1).getName()),
                "The bird story must be chronological even if the repository is newest-first");
        require(Boolean.TRUE.equals(historyButtons.get(0).getClientProperty(
                        "RingLog.historySelected")),
                "The opened event should be visibly selected in its history");

        JScrollPane detailScroll = onEdt(() -> descendants(
                panel, JScrollPane.class
        ).stream().filter(scroll -> "captureDetailScroll".equals(scroll.getName()))
                .findFirst()
                .orElseThrow());
        SwingUtilities.invokeAndWait(() -> detailScroll.getVerticalScrollBar()
                .getModel().setRangeProperties(320, 120, 0, 1_000, false));
        require(onEdt(() -> detailScroll.getVerticalScrollBar().getValue()) > 0,
                "The test must begin with the detail scrolled away from its header");

        JButton recoveryButton = historyButtons.get(1);
        SwingUtilities.invokeAndWait(recoveryButton::doClick);
        waitForLabel(panel, "Recuperación · 12 ene 2025");
        waitForScrollTop(detailScroll);
        JButton edit = onEdt(() -> descendants(panel, JButton.class).stream()
                .filter(button -> "Editar este registro".equals(button.getText()))
                .findFirst()
                .orElseThrow());
        SwingUtilities.invokeAndWait(edit::doClick);
        require(editRequest.get() == recovery,
                "Each moment in the history must remain independently editable");
    }

    public static void detailShowsEverySelectedBirdStatus() throws Exception {
        String historical = "Valor antiguo, tal como se guardó";
        BirdEventDetail detail = historyDetail(
                41L, EventType.RINGING, "2024-12-28", "ELS RAFALS",
                BirdStatuses.encode(List.of("F2", "E0", historical))
        );
        BirdEventRepository repository = new BirdEventRepository("unused.db") {
            @Override
            public Optional<BirdEventDetail> findDetail(long eventId) {
                return Optional.of(detail);
            }

            @Override
            public List<BirdEventTimelineItem> findEventsByBird(long birdId) {
                return List.of();
            }
        };
        CaptureDetailPanel panel = onEdt(() -> new CaptureDetailPanel(
                repository, () -> { }, ignored -> { }
        ));

        SwingUtilities.invokeAndWait(() -> panel.setEventId(detail.id()));
        waitForLabel(panel, "Estados del ave");
        String statuses = onEdt(() -> descendants(panel, JTextArea.class).stream()
                .filter(area -> "birdStatusDescription".equals(area.getName()))
                .findFirst()
                .orElseThrow()
                .getText());
        require(statuses.lines().toList().equals(List.of(
                        "F2 · Lesiones previas y enfermedades — Presencia de garrapatas",
                        "E0 · Manipulaciones — Extracción de sangre",
                        historical
                )),
                "Read-only details must show every status in the order it was saved: " + statuses);
    }

    private static BirdEventTimelineItem timelineEvent(
            long id,
            long birdId,
            String ringNumber,
            EventType type,
            String date,
            String observations
    ) {
        return new BirdEventTimelineItem(
                id, birdId, ringNumber, type, date, "17:35:00",
                "TURDUS PHILOMELOS", "ELS RAFALS", observations,
                null, null
        );
    }

    private static BirdEventDetail historyDetail(
            long id,
            EventType type,
            String date,
            String place
    ) {
        return historyDetail(id, type, date, place, null);
    }

    private static BirdEventDetail historyDetail(
            long id,
            EventType type,
            String date,
            String place,
            String status
    ) {
        return new BirdEventDetail(
                id, 7L, "V33924", "TURDUS PHILOMELOS", type,
                date, "17:35:00", place, null, null, null,
                "U", "4", null, null, null, status, null, null,
                null, null, null, null, null, null, null, null,
                null, null, null, null, null,
                "Historia de la anilla", false, List.of()
        );
    }

    public static void detailHidesResolvedReviewWithoutDiscardingHistoryOrPhotos() throws Exception {
        Path root = Files.createTempDirectory("ringlog-review-detail-").toAbsolutePath().normalize();
        CaptureDetailPanel[] holder = new CaptureDetailPanel[1];
        String historicalNote = "Fecha y hora discrepaban entre los documentos originales.\n"
                + "Esta nota forma parte del historial y debe conservarse al resolver ambas revisiones.";
        try {
            AppPaths paths = AppPaths.forDataRoot(root);
            Database.initialize(paths.databasePath().toString());
            Files.createDirectories(paths.eventPhotosDirectory());
            Path photo = paths.eventPhotosDirectory().resolve("review-photo.png");
            String photoReference = new MediaPathResolver(paths).toEventReference(PhotoArea.EVENTS, photo);
            require(ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), "png", photo.toFile()),
                    "The isolated review fixture needs a readable photo");
            try (var connection = Database.getConnection(paths.databasePath().toString());
                 var statement = connection.createStatement()) {
                statement.execute("""
                        INSERT INTO species(id, stable_key, scientific_name)
                        VALUES(1, 'review-species', 'Review species')
                        """);
                statement.execute("""
                        INSERT INTO bird(id, stable_key, ring_number, species_id)
                        VALUES(1, 'review-bird', 'REV-01', 1)
                        """);
                statement.execute("""
                        INSERT INTO import_batch(
                            id, stable_key, source_format, format_version, source_name, import_mode
                        ) VALUES(1, 'review-batch', 'TEST', '1', 'Review fixture', 'MERGE')
                        """);
                try (var event = connection.prepareStatement("""
                        INSERT INTO bird_event(
                            id, stable_key, bird_id, event_type, event_date, event_time,
                            review_status, review_note, observations
                        ) VALUES(
                            1, 'review-event', 1, 'RINGING', '2024-12-28', '10:30',
                            'REVIEW', ?, 'Notas de campo conservadas'
                        )
                        """)) {
                    event.setString(1, historicalNote);
                    event.executeUpdate();
                }
                statement.execute("""
                        INSERT INTO migration_conflict(
                            id, stable_key, conflict_key, import_batch_id, event_id, ring_number,
                            conflict_type, event_type, field_name, canonical_value, alternative_value, status
                        ) VALUES
                            (1, 'review-date', 'REVIEW-DATE', 1, 1, 'REV-01', 'FIELD_CONFLICT',
                             'RINGING', 'event_date', '2024-12-28', '2024-12-29', 'PENDING_REVIEW'),
                            (2, 'review-time', 'REVIEW-TIME', 1, 1, 'REV-01', 'FIELD_CONFLICT',
                             'RINGING', 'event_time', '10:30', '10:35', 'PENDING_REVIEW')
                        """);
                try (var image = connection.prepareStatement("""
                        INSERT INTO event_photo(id, stable_key, event_id, file_name, file_path, mime_type)
                        VALUES(1, 'review-photo', 1, 'review-photo.png', ?, 'image/png')
                        """)) {
                    image.setString(1, photoReference);
                    image.executeUpdate();
                }
            }
            BirdEventRepository repository = new BirdEventRepository(paths);
            require(repository.findDetail(1L).isPresent() && repository.findEventsByBird(1L).size() == 1,
                    "The isolated fixture must expose one real event and its history");
            holder[0] = onEdt(() -> new CaptureDetailPanel(repository, () -> { }));
            CaptureDetailPanel panel = holder[0];
            SwingUtilities.invokeAndWait(() -> panel.setEventId(1L));
            waitForLabel(panel, "Anilla REV-01 · 1 registro");
            requireReviewPresentation(panel, true, historicalNote);

            ConflictResolutionService resolutions = new ConflictResolutionService(paths.databasePath().toString());
            resolutions.resolve(1L, ResolutionRequest.canonical("Fecha confirmada"));
            require("REVIEW".equals(repository.findDetail(1L).orElseThrow().reviewStatus()),
                    "Resolving one of two conflicts must keep the event pending review");
            SwingUtilities.invokeAndWait(() -> panel.setEventId(1L));
            waitForLabel(panel, "Anilla REV-01 · 1 registro");
            requireReviewPresentation(panel, true, historicalNote);

            resolutions.resolve(2L, ResolutionRequest.alternative("Hora confirmada"));
            BirdEventDetail resolved = repository.findDetail(1L).orElseThrow();
            require("OK".equals(resolved.reviewStatus()) && historicalNote.equals(resolved.reviewNote())
                            && "10:35".equals(resolved.eventTime()) && resolved.photoPaths().size() == 1,
                    "Resolving the final conflict must retain review evidence and photos while applying the chosen time");
            SwingUtilities.invokeAndWait(() -> panel.setEventId(1L));
            waitForLabel(panel, "Anilla REV-01 · 1 registro");
            requireReviewPresentation(panel, false, historicalNote);
            try (var connection = Database.getConnection(paths.databasePath().toString());
                 var statement = connection.createStatement();
                 var result = statement.executeQuery("""
                         SELECT COUNT(*) FROM migration_conflict
                         WHERE event_id=1 AND status='RESOLVED'
                         """)) {
                require(result.next() && result.getInt(1) == 2,
                        "Both conflicts must remain recorded as resolved rather than being deleted");
            }
        } finally {
            SwingUtilities.invokeAndWait(() -> {
                if (holder[0] != null) descendants(holder[0], EventPhotoGallery.class).forEach(EventPhotoGallery::dispose);
            });
            Path temporaryRoot = Path.of(System.getProperty("java.io.tmpdir")).toAbsolutePath().normalize();
            require(root.startsWith(temporaryRoot) && !root.equals(temporaryRoot),
                    "Only this test's isolated temporary directory may be removed");
            try (var files = Files.walk(root)) {
                for (Path file : files.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(file);
            }
        }
    }

    private static void requireReviewPresentation(CaptureDetailPanel panel, boolean pending, String historicalNote)
            throws Exception {
        onEdt(() -> {
            List<String> labels = descendants(panel, JLabel.class).stream().map(JLabel::getText).toList();
            require(!labels.contains("Archivo y revisión") && !labels.contains("Estado de revisión")
                            && !labels.contains("Nota de revisión") && !labels.contains("Correcto")
                            && !labels.contains("Fotografías"),
                    "The removed archive section must not duplicate review or photo information");
            long warnings = labels.stream().filter("Este registro necesita revisión"::equals).count();
            List<JTextArea> reviewNotes = descendants(panel, JTextArea.class).stream()
                    .filter(area -> historicalNote.equals(area.getText())).toList();
            require(warnings == (pending ? 1 : 0) && reviewNotes.size() == (pending ? 1 : 0),
                    "Only a pending review may show one warning and one copy of its historical note");
            if (pending) require(reviewNotes.get(0).getLineWrap(), "The pending review note must wrap instead of being cut off");
            require(labels.contains("Notas de campo") && labels.contains("1 / 1"),
                    "Hiding review information must keep field notes and the existing photo available");
            require(descendants(panel, DetailSection.class).stream().anyMatch(section ->
                            descendants(section, JLabel.class).stream().anyMatch(label -> "El ave".equals(label.getText()))
                                    && descendants(section, EventPhotoGallery.class).size() == 1),
                    "The existing photo gallery must remain embedded in El ave throughout resolution");
            return null;
        });
    }

    private static CaptureListPanel populatedDiary() throws Exception {
        List<BirdEventTimelineItem> events = new ArrayList<>();
        for (int index = 0; index < 150; index++) {
            boolean control = index < 75;
            String eventDate = index < 20
                    ? "2026-02-09"
                    : index < 30
                            ? "2026-02-10"
                            : index < 75 ? "2026-03-01" : "2025-01-03";
            events.add(new BirdEventTimelineItem(
                    index + 1L,
                    index + 1L,
                    "V" + (25000 + index),
                    control ? EventType.CONTROL : EventType.RINGING,
                    eventDate,
                    "10:30:00",
                    "TURDUS PHILOMELOS",
                    control ? "ELS RAFALS" : "CUIXAC",
                    null,
                    null,
                    null
            ));
        }

        BirdEventRepository repository = new BirdEventRepository("unused.db") {
            @Override
            public List<BirdEventTimelineItem> findTimeline() {
                return events;
            }
        };
        CaptureListPanel panel = onEdt(() -> new CaptureListPanel(
                repository,
                ignored -> { },
                () -> { }
        ));
        SwingUtilities.invokeAndWait(panel::refresh);
        waitForCardCount(panel, 30);
        return panel;
    }

    private static void selectComboLabel(JComboBox<?> combo, String label)
            throws Exception {
        Object item = onEdt(() -> {
            for (int index = 0; index < combo.getItemCount(); index++) {
                Object candidate = combo.getItemAt(index);
                if (label.equals(candidate.toString())) {
                    return candidate;
                }
            }
            return null;
        });
        require(item != null, "Missing date filter option: " + label);
        SwingUtilities.invokeAndWait(() -> combo.setSelectedItem(item));
    }

    private static void waitForCardCount(
            CaptureListPanel panel,
            int expected
    ) throws Exception {
        long deadline = System.nanoTime() + 5_000_000_000L;
        int actual;
        do {
            actual = onEdt(() -> descendants(panel, BirdEventCard.class).size());
            if (actual == expected && !onEdt(() -> Boolean.TRUE.equals(
                    panel.getClientProperty("RingLog.filterPending")))) {
                return;
            }
            Thread.sleep(20);
        } while (System.nanoTime() < deadline);
        throw new AssertionError(
                "Expected " + expected + " visible diary cards, got " + actual
        );
    }

    private static void waitForFirstVisibleRing(
            CaptureListPanel panel,
            String expectedRing
    ) throws Exception {
        long deadline = System.nanoTime() + 5_000_000_000L;
        String actual;
        do {
            actual = onEdt(() -> descendants(panel, BirdEventCard.class).stream()
                    .findFirst()
                    .map(card -> card.getAccessibleContext().getAccessibleName())
                    .orElse(""));
            if (actual.endsWith(" · " + expectedRing)) {
                return;
            }
            Thread.sleep(20);
        } while (System.nanoTime() < deadline);
        throw new AssertionError(
                "Expected first visible ring " + expectedRing + ", got " + actual
        );
    }

    private static void waitForLabel(Component component, String expected)
            throws Exception {
        long deadline = System.nanoTime() + 5_000_000_000L;
        do {
            boolean found = onEdt(() -> descendants(component, JLabel.class)
                    .stream()
                    .anyMatch(label -> expected.equals(label.getText())));
            if (found) {
                return;
            }
            Thread.sleep(20);
        } while (System.nanoTime() < deadline);
        throw new AssertionError("Missing label: " + expected);
    }

    private static void waitForScrollTop(JScrollPane scrollPane) throws Exception {
        long deadline = System.nanoTime() + 5_000_000_000L;
        do {
            boolean atTop = onEdt(() ->
                    scrollPane.getVerticalScrollBar().getValue() == 0
                            && scrollPane.getViewport().getViewPosition().y == 0
            );
            if (atTop) {
                return;
            }
            Thread.sleep(20);
        } while (System.nanoTime() < deadline);
        throw new AssertionError(
                "Switching history events should return the detail to its header"
        );
    }

    private static <T> T onEdt(Supplier<T> action) throws Exception {
        if (SwingUtilities.isEventDispatchThread()) {
            return action.get();
        }
        AtomicReference<T> result = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> result.set(action.get()));
        return result.get();
    }

    private static boolean containsItem(JComboBox<?> combo, Object expected) {
        for (int index = 0; index < combo.getItemCount(); index++) {
            if (expected.equals(combo.getItemAt(index))) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsItemLabel(JComboBox<?> combo, String expected) {
        for (int index = 0; index < combo.getItemCount(); index++) {
            Object item = combo.getItemAt(index);
            if (item != null && expected.equals(item.toString())) {
                return true;
            }
        }
        return false;
    }

    private static <T extends Component> List<T> descendants(
            Component component,
            Class<T> type
    ) {
        List<T> matches = new ArrayList<>();
        if (type.isInstance(component)) {
            matches.add(type.cast(component));
        }
        if (component instanceof Container container) {
            for (Component child : container.getComponents()) {
                matches.addAll(descendants(child, type));
            }
        }
        return matches;
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    public static void main(String[] args) throws Exception {
        sidebarUsesNaturalEventLanguage();
        diaryCardMakesTheEventTypeVisible();
        diaryCardShowsTheWholeJourneyWithoutReplacingCurrentType();
        diaryCardUsesNaturalEmptyCopy();
        eventFormUsesSchemaFieldsInsteadOfEventCoordinates();
        emptyDiaryOffersANewRecord();
        longDiaryCanBeRevealedProgressively();
        activeTypeFilterShowsMoreThanTheDefaultPage();
        placeAndDateFiltersUseTheWholeLoadedDiary();
        archiveAlternatesDayMonthAndYearFilters();
        archiveCanOrderRecordsByDateInBothDirections();
        exportUsesEveryFilteredRecordNotOnlyVisibleCards();
        calendarExplainsDaysWithoutMatchingEntries();
        exactRingSearchSeparatesItsHistoryFromNoteMentions();
        detailShowsEveryFieldAndOffersIntegratedEditing();
        detailShowsEverySelectedBirdStatus();
        detailHidesResolvedReviewWithoutDiscardingHistoryOrPhotos();
        detailConnectsAndNavigatesEveryEventOfTheSameBird();
        System.out.println("BirdEventUiTest: PASS");
    }
}
