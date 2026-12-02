package com.adelylria.ringlog.ui.components;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Insets;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.IntSupplier;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.JViewport;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.View;
import com.adelylria.ringlog.model.BirdStatusCatalog;
import com.adelylria.ringlog.model.BirdStatuses;
import com.adelylria.ringlog.ui.theme.RoundedBorder;
import com.adelylria.ringlog.ui.theme.UiKit;

/** Edits the record's state selection in place. EDT only. */
public final class BirdStatusSelector extends JPanel {
    private static final int INITIAL_WIDTH = 430;
    private final JButton choose = UiKit.secondaryButton("Elegir estados");
    private final JLabel count = UiKit.muted("");
    private final JTextArea summary = new ReadableText("", this::availableWidth);
    private List<String> codes = List.of();
    private Chooser chooser;

    public BirdStatusSelector() {
        super(new BorderLayout(0, 6));
        setOpaque(false);
        setName("birdStatusField");
        getAccessibleContext().setAccessibleName("Estados del ave");
        choose.setName("chooseBirdStatuses");
        choose.setMargin(new Insets(4, 10, 4, 10));
        choose.getAccessibleContext().setAccessibleDescription(
                "Seleccionar uno o varios estados del ave.");
        choose.addActionListener(event -> toggleChooser());
        count.setName("birdStatusSelectionCount");
        JPanel header = new JPanel(new BorderLayout(8, 0));
        header.setOpaque(false);
        header.add(count, BorderLayout.CENTER);
        header.add(choose, BorderLayout.EAST);
        add(header, BorderLayout.NORTH);
        summary.setName("birdStatusSelectionSummary");
        summary.setBorder(new RoundedBorder(null, 14, 1, new Insets(7, 10, 7, 10)));
        summary.getAccessibleContext().setAccessibleName("Códigos y descripciones de los estados seleccionados");
        add(summary, BorderLayout.CENTER);
        updateSummary();
    }

    @Override
    public void setBounds(int x, int y, int width, int height) {
        boolean widthChanged = width != getWidth();
        super.setBounds(x, y, width, height);
        if (widthChanged) revalidate();
    }

    public List<String> getCodes() { return codes; }

    public String encodedValue() {
        return BirdStatuses.encode(codes);
    }

    public void setEncodedValue(String value) {
        closeChooser();
        updateCodes(BirdStatuses.decode(value));
    }

    public void setCodes(Collection<String> values) {
        setEncodedValue(BirdStatuses.encode(values));
    }

    public void closeChooser() {
        if (chooser == null) return;
        remove(chooser.panel());
        chooser = null;
        choose.setText("Elegir estados");
        updateSummary();
    }

    private int availableWidth() {
        return getWidth() > 0 ? getWidth() : INITIAL_WIDTH;
    }

    private void updateCodes(List<String> normalized) {
        if (codes.equals(normalized)) return;
        codes = normalized;
        updateSummary();
    }

    private void updateSummary() {
        count.setText(codes.isEmpty() ? "Sin indicar" : codes.size() == 1
                ? "1 seleccionado" : codes.size() + " seleccionados");
        summary.setVisible(chooser == null && !codes.isEmpty());
        if (chooser == null) {
            summary.setText(String.join("\n", codes.stream().map(BirdStatusSelector::description).toList()));
            summary.setCaretPosition(0);
        }
        revalidate();
        repaint();
    }

    private static String description(String code) {
        return BirdStatusCatalog.find(code).map(BirdStatusCatalog.Entry::displayLabel)
                .orElse(code + " · Valor histórico conservado (fuera del catálogo)");
    }

    private void toggleChooser() {
        if (chooser != null) {
            closeChooser();
            return;
        }
        Chooser opened = createChooser();
        chooser = opened;
        add(opened.panel(), BorderLayout.SOUTH);
        choose.setText("Cerrar opciones");
        updateSummary();
        SwingUtilities.invokeLater(() -> {
            if (chooser != opened || !isShowing()) return;
            JViewport viewport = (JViewport) SwingUtilities.getAncestorOfClass(JViewport.class, this);
            if (viewport != null && getParent() instanceof JComponent field) {
                int visibleHeight = Math.min(field.getHeight(), viewport.getExtentSize().height);
                field.scrollRectToVisible(new Rectangle(0, 0, field.getWidth(), visibleHeight));
            }
            opened.search().requestFocusInWindow();
        });
    }

    private Chooser createChooser() {
        JPanel page = new JPanel(new BorderLayout(0, 8));
        page.setName("birdStatusChooser");
        page.setOpaque(false);
        page.setBorder(new RoundedBorder(null, 14, 1, new Insets(8, 10, 8, 10)));
        FormChanges.excludeFromSnapshot(page);
        JTextField search = new JTextField();
        search.setName("birdStatusSearch");
        search.putClientProperty("JTextField.placeholderText", "Buscar por código o descripción");
        search.getAccessibleContext().setAccessibleName("Buscar por código, categoría o descripción");

        JCheckBox selectedOnly = new JCheckBox("Solo marcados");
        selectedOnly.setName("birdStatusSelectedOnly");
        selectedOnly.getAccessibleContext().setAccessibleName("Mostrar solo los estados marcados");
        selectedOnly.setOpaque(false);
        JButton clear = UiKit.secondaryButton("Quitar todos");
        clear.setName("clearBirdStatuses");
        clear.setMargin(new Insets(3, 8, 3, 8));
        clear.setEnabled(!codes.isEmpty());
        JPanel tools = new WrappingPanel(6, 4);
        tools.add(selectedOnly);
        tools.add(clear);
        JTextArea hint = new ReadableText("La selección se guarda con la ficha.",
                () -> availableWidth() - page.getInsets().left - page.getInsets().right);
        hint.setName("birdStatusSaveHint");
        hint.setFocusable(false);
        hint.setForeground(UiKit.mutedColor());
        JPanel heading = new JPanel(new BorderLayout(0, 6));
        heading.setOpaque(false);
        heading.add(search, BorderLayout.NORTH);
        heading.add(tools, BorderLayout.CENTER);
        heading.add(hint, BorderLayout.SOUTH);
        page.add(heading, BorderLayout.NORTH);

        Map<String, List<String>> grouped = new LinkedHashMap<>();
        BirdStatusCatalog.entries().forEach(entry -> grouped.computeIfAbsent(entry.category(), ignored -> new ArrayList<>()).add(entry.code()));
        for (String code : codes) if (BirdStatusCatalog.find(code).isEmpty()) {
            grouped.computeIfAbsent("Valores históricos", ignored -> new ArrayList<>()).add(code);
        }
        JPanel choices = UiKit.verticalScrollPanel();
        JScrollPane scroll = new JScrollPane(choices);
        scroll.setName("birdStatusOptionsScroll");
        scroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.getVerticalScrollBar().setUnitIncrement(24);
        scroll.setMinimumSize(new Dimension(0, 184));
        scroll.setPreferredSize(new Dimension(0, 184));
        IntSupplier optionsWidth = () -> {
            int width = scroll.getViewport().getWidth();
            if (width > 0) return width;
            Insets pageInsets = page.getInsets();
            return availableWidth() - pageInsets.left - pageInsets.right - 20;
        };
        List<OptionGroup> groups = new ArrayList<>();
        grouped.forEach((category, values) -> {
            JPanel group = new JPanel();
            group.setOpaque(false);
            group.setLayout(new BoxLayout(group, BoxLayout.Y_AXIS));
            group.setBorder(BorderFactory.createEmptyBorder(0, 0, 6, 0));
            JTextArea title = new ReadableText(category, optionsWidth);
            title.setFont(title.getFont().deriveFont(Font.BOLD));
            title.setFocusable(false);
            group.add(title);
            group.add(Box.createVerticalStrut(2));
            List<OptionRow> rows = new ArrayList<>();
            for (String code : values) {
                BirdStatusCatalog.Entry entry = BirdStatusCatalog.find(code).orElse(null);
                String readable = entry == null
                        ? code + "\nValor histórico conservado; puedes desmarcarlo para quitarlo."
                        : entry.description();
                JCheckBox check = new JCheckBox(entry == null ? "Histórico" : code, codes.contains(code));
                check.setOpaque(false);
                check.setName("birdStatusOption-" + code);
                check.getAccessibleContext().setAccessibleName(description(code));
                JTextArea text = new ReadableText(readable, () -> optionsWidth.getAsInt()
                        - check.getPreferredSize().width - 8);
                text.setFocusable(false);
                text.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
                text.addMouseListener(new MouseAdapter() {
                    @Override public void mouseClicked(MouseEvent event) { check.doClick(); }
                });
                JPanel row = new JPanel(new BorderLayout(8, 0)) {
                    @Override public Dimension getMaximumSize() {
                        return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
                    }
                };
                row.setOpaque(false);
                row.setAlignmentX(Component.LEFT_ALIGNMENT);
                row.setBorder(BorderFactory.createEmptyBorder(2, 0, 2, 0));
                row.add(check, BorderLayout.WEST);
                row.add(text, BorderLayout.CENTER);
                group.add(row);
                rows.add(new OptionRow(code, row, check, searchable(code + " " + category + " " + readable)));
            }
            group.setAlignmentX(Component.LEFT_ALIGNMENT);
            choices.add(group);
            groups.add(new OptionGroup(group, rows));
        });
        JTextArea noMatches = new ReadableText("No hay estados que coincidan con la búsqueda.", optionsWidth);
        noMatches.setName("birdStatusNoMatches");
        noMatches.setFocusable(false);
        noMatches.setForeground(UiKit.mutedColor());
        noMatches.setVisible(false);
        choices.add(noMatches);
        scroll.getViewport().addComponentListener(new ComponentAdapter() {
            private int previousWidth;

            @Override
            public void componentResized(ComponentEvent event) {
                int width = event.getComponent().getWidth();
                if (width == previousWidth) return;
                previousWidth = width;
                groups.forEach(group -> group.component().invalidate());
                choices.revalidate();
            }
        });
        page.add(scroll, BorderLayout.CENTER);
        Runnable filter = () -> {
            String query = searchable(search.getText().trim());
            boolean anyMatch = false;
            for (OptionGroup group : groups) {
                boolean any = false;
                for (OptionRow row : group.rows()) {
                    boolean visible = row.searchText().contains(query)
                            && (!selectedOnly.isSelected() || row.check().isSelected());
                    row.component().setVisible(visible);
                    any |= visible;
                }
                group.component().setVisible(any);
                anyMatch |= any;
            }
            if (!anyMatch) {
                noMatches.setText(selectedOnly.isSelected() && query.isEmpty()
                        ? "Todavía no hay estados seleccionados."
                        : "No hay estados que coincidan con la búsqueda.");
            }
            noMatches.setVisible(!anyMatch);
            choices.revalidate();
            choices.repaint();
        };
        Runnable searchChanged = () -> {
            filter.run();
            scroll.getViewport().setViewPosition(new Point());
        };
        search.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent event) { searchChanged.run(); }
            public void removeUpdate(DocumentEvent event) { searchChanged.run(); }
            public void changedUpdate(DocumentEvent event) { searchChanged.run(); }
        });
        selectedOnly.addActionListener(event -> searchChanged.run());
        for (OptionGroup group : groups) {
            for (OptionRow row : group.rows()) {
                row.check().addActionListener(event -> {
                    LinkedHashSet<String> selected = new LinkedHashSet<>(codes);
                    if (row.check().isSelected()) selected.add(row.code()); else selected.remove(row.code());
                    updateCodes(List.copyOf(selected));
                    clear.setEnabled(!codes.isEmpty());
                    if (selectedOnly.isSelected()) {
                        if (row.check().isFocusOwner() && !row.check().isSelected()) {
                            selectedOnly.requestFocusInWindow();
                        }
                        filter.run();
                    }
                });
            }
        }
        clear.addActionListener(event -> {
            for (OptionGroup group : groups) {
                for (OptionRow row : group.rows()) row.check().setSelected(false);
            }
            updateCodes(List.of());
            selectedOnly.requestFocusInWindow();
            clear.setEnabled(false);
            filter.run();
        });
        search.addActionListener(event -> searchChanged.run());
        page.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
                .put(KeyStroke.getKeyStroke("ESCAPE"), "closeBirdStatuses");
        page.getActionMap().put("closeBirdStatuses", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent event) {
                closeChooser();
                choose.requestFocusInWindow();
            }
        });
        return new Chooser(page, search);
    }

    private static String searchable(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
    }

    private record OptionRow(String code, JPanel component, JCheckBox check, String searchText) { }
    private record OptionGroup(JPanel component, List<OptionRow> rows) { }
    private record Chooser(JPanel panel, JTextField search) { }

    private static final class ReadableText extends JTextArea {
        private final IntSupplier availableWidth;

        ReadableText(String text, IntSupplier availableWidth) {
            super(text);
            this.availableWidth = availableWidth;
            setAlignmentX(Component.LEFT_ALIGNMENT);
            setEditable(false);
            setOpaque(false);
            setLineWrap(true);
            setWrapStyleWord(true);
            setFont(javax.swing.UIManager.getFont("Label.font"));
        }

        @Override
        public Dimension getPreferredSize() {
            Insets insets = getInsets();
            int textWidth = Math.max(1, availableWidth.getAsInt() - insets.left - insets.right);
            View text = getUI().getRootView(this);
            text.setSize(textWidth, Short.MAX_VALUE);
            int height = (int) Math.ceil(text.getPreferredSpan(View.Y_AXIS));
            return new Dimension(0, height + insets.top + insets.bottom);
        }

        @Override
        public Dimension getMinimumSize() {
            return getPreferredSize();
        }

        @Override
        public Dimension getMaximumSize() {
            return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
        }
    }
}
