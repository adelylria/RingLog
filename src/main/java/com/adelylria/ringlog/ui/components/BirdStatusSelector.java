package com.adelylria.ringlog.ui.components;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GraphicsConfiguration;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.ActionEvent;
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
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import com.adelylria.ringlog.model.BirdStatusCatalog;
import com.adelylria.ringlog.model.BirdStatuses;
import com.adelylria.ringlog.ui.theme.UiKit;

/** Multiple official states, with a separate modal draft that is committed only by Aplicar. EDT only. */
public final class BirdStatusSelector extends JPanel {
    private final JButton choose = UiKit.secondaryButton("Elegir estados");
    private final JLabel count = UiKit.muted("");
    private final JTextArea summary = new ReadableText("");
    private final JScrollPane selectedScroll = new JScrollPane(summary);
    private List<String> codes = List.of();

    public BirdStatusSelector() {
        super(new BorderLayout(0, 6));
        setOpaque(false);
        setName("birdStatusField");
        getAccessibleContext().setAccessibleName("Estados del ave");
        choose.setName("chooseBirdStatuses");
        choose.getAccessibleContext().setAccessibleDescription(
                "Seleccionar uno o varios estados del ave.");
        choose.addActionListener(event -> openChooser());
        count.setName("birdStatusSelectionCount");
        JPanel header = new JPanel(new BorderLayout(8, 0));
        header.setOpaque(false);
        header.add(count, BorderLayout.CENTER);
        header.add(choose, BorderLayout.EAST);
        add(header, BorderLayout.NORTH);
        summary.setName("birdStatusSelectionSummary");
        summary.getAccessibleContext().setAccessibleName("Códigos y descripciones de los estados seleccionados");
        selectedScroll.setName("birdStatusSelectedScroll");
        selectedScroll.setBorder(null);
        selectedScroll.setOpaque(false);
        selectedScroll.getViewport().setOpaque(false);
        selectedScroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        selectedScroll.getVerticalScrollBar().setUnitIncrement(18);
        add(selectedScroll, BorderLayout.CENTER);
        updateSummary();
    }

    public List<String> getCodes() { return codes; }
    public String encodedValue() { return BirdStatuses.encode(codes); }
    public void setEncodedValue(String value) { updateCodes(BirdStatuses.decode(value)); }

    public void setCodes(Collection<String> values) {
        updateCodes(BirdStatuses.decode(BirdStatuses.encode(values)));
    }

    private void updateCodes(List<String> normalized) {
        if (codes.equals(normalized)) return;
        codes = normalized;
        updateSummary();
    }

    private void updateSummary() {
        count.setText(codes.isEmpty() ? "Sin indicar" : codes.size() == 1
                ? "1 estado seleccionado" : codes.size() + " estados seleccionados");
        summary.setText(String.join("\n", codes.stream().map(BirdStatusSelector::description).toList()));
        selectedScroll.setVisible(!codes.isEmpty());
        summary.setCaretPosition(0);
        selectedScroll.setPreferredSize(new Dimension(0, Math.min(158, Math.max(44, codes.size() * 36))));
        revalidate();
        repaint();
    }

    private static String description(String code) {
        return BirdStatusCatalog.find(code).map(BirdStatusCatalog.Entry::displayLabel)
                .orElse(code + " · Valor histórico conservado (fuera del catálogo)");
    }

    private void openChooser() {
        if (!choose.isEnabled()) return;
        Window owner = SwingUtilities.getWindowAncestor(this);
        JDialog dialog = new JDialog(owner, "Estados del ave", JDialog.ModalityType.APPLICATION_MODAL);
        dialog.setName("birdStatusDialog");
        dialog.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        JPanel page = new JPanel(new BorderLayout(0, 12));
        page.setBorder(BorderFactory.createEmptyBorder(16, 18, 16, 18));
        JTextField search = new JTextField();
        search.setName("birdStatusSearch");
        search.getAccessibleContext().setAccessibleName("Buscar por código, categoría o descripción");
        JLabel searchLabel = UiKit.muted("Buscar por código o descripción");
        searchLabel.setLabelFor(search);
        JPanel heading = new JPanel(new BorderLayout(0, 6));
        heading.setOpaque(false);
        heading.add(searchLabel, BorderLayout.NORTH);
        heading.add(search, BorderLayout.CENTER);
        page.add(heading, BorderLayout.NORTH);

        LinkedHashSet<String> draft = new LinkedHashSet<>(codes);
        Map<String, List<String>> grouped = new LinkedHashMap<>();
        BirdStatusCatalog.entries().forEach(entry -> grouped.computeIfAbsent(entry.category(), ignored -> new ArrayList<>()).add(entry.code()));
        for (String code : codes) if (BirdStatusCatalog.find(code).isEmpty()) {
            grouped.computeIfAbsent("Valores históricos", ignored -> new ArrayList<>()).add(code);
        }
        JPanel choices = new JPanel();
        choices.setOpaque(false);
        choices.setLayout(new BoxLayout(choices, BoxLayout.Y_AXIS));
        Map<String, JCheckBox> checkboxes = new LinkedHashMap<>();
        List<OptionGroup> groups = new ArrayList<>();
        JLabel dialogCount = UiKit.muted("");
        dialogCount.setName("birdStatusDialogCount");
        Runnable updateCount = () -> dialogCount.setText(draft.isEmpty() ? "Sin indicar"
                : draft.size() == 1 ? "1 estado seleccionado" : draft.size() + " estados seleccionados");
        grouped.forEach((category, values) -> {
            JPanel group = new JPanel();
            group.setOpaque(false);
            group.setLayout(new BoxLayout(group, BoxLayout.Y_AXIS));
            group.setBorder(BorderFactory.createEmptyBorder(0, 0, 12, 0));
            JLabel title = UiKit.valueLabel(category);
            title.setAlignmentX(Component.LEFT_ALIGNMENT);
            group.add(title);
            group.add(Box.createVerticalStrut(5));
            List<OptionRow> rows = new ArrayList<>();
            for (String code : values) {
                BirdStatusCatalog.Entry entry = BirdStatusCatalog.find(code).orElse(null);
                String readable = entry == null
                        ? code + "\nValor histórico conservado; puedes desmarcarlo para quitarlo."
                        : entry.description();
                JCheckBox check = new JCheckBox(entry == null ? "Histórico" : code, draft.contains(code));
                check.setOpaque(false);
                check.setName("birdStatusOption-" + code);
                check.getAccessibleContext().setAccessibleName(description(code));
                check.addItemListener(event -> {
                    if (check.isSelected()) draft.add(code); else draft.remove(code);
                    updateCount.run();
                });
                JTextArea text = new ReadableText(readable);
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
                row.setBorder(BorderFactory.createEmptyBorder(4, 0, 4, 0));
                row.add(check, BorderLayout.WEST);
                row.add(text, BorderLayout.CENTER);
                group.add(row);
                checkboxes.put(code, check);
                rows.add(new OptionRow(row, searchable(code + " " + category + " " + readable)));
            }
            group.setAlignmentX(Component.LEFT_ALIGNMENT);
            choices.add(group);
            groups.add(new OptionGroup(group, rows));
        });
        JLabel noMatches = UiKit.muted("No hay estados que coincidan con la búsqueda.");
        noMatches.setName("birdStatusNoMatches");
        noMatches.setVisible(false);
        noMatches.setAlignmentX(Component.LEFT_ALIGNMENT);
        choices.add(noMatches);
        JScrollPane scroll = new JScrollPane(choices);
        scroll.setName("birdStatusOptionsScroll");
        scroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.getVerticalScrollBar().setUnitIncrement(24);
        page.add(scroll, BorderLayout.CENTER);
        Runnable filter = () -> {
            String query = searchable(search.getText().trim());
            boolean anyMatch = false;
            for (OptionGroup group : groups) {
                boolean any = false;
                for (OptionRow row : group.rows()) {
                    boolean visible = row.searchText().contains(query);
                    row.component().setVisible(visible);
                    any |= visible;
                }
                group.component().setVisible(any);
                anyMatch |= any;
            }
            noMatches.setVisible(!anyMatch);
            choices.revalidate();
            choices.repaint();
            scroll.getViewport().setViewPosition(new java.awt.Point(0, 0));
        };
        search.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent event) { filter.run(); }
            public void removeUpdate(DocumentEvent event) { filter.run(); }
            public void changedUpdate(DocumentEvent event) { filter.run(); }
        });
        JButton clear = UiKit.secondaryButton("Sin indicar");
        clear.setName("clearBirdStatuses");
        clear.addActionListener(event -> checkboxes.values().forEach(check -> check.setSelected(false)));
        JButton cancel = UiKit.secondaryButton("Cancelar");
        cancel.setName("cancelBirdStatuses");
        cancel.addActionListener(event -> dialog.dispose());
        JButton apply = UiKit.primaryButton("Aplicar");
        apply.setName("applyBirdStatuses");
        apply.addActionListener(event -> {
            updateCodes(List.copyOf(draft));
            dialog.dispose();
        });
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        actions.setOpaque(false);
        actions.add(cancel);
        actions.add(apply);
        JPanel actionRow = new JPanel(new BorderLayout(8, 0));
        actionRow.setOpaque(false);
        actionRow.add(clear, BorderLayout.WEST);
        actionRow.add(actions, BorderLayout.EAST);
        JPanel footer = new JPanel(new BorderLayout(0, 8));
        footer.setOpaque(false);
        footer.add(dialogCount, BorderLayout.NORTH);
        footer.add(actionRow, BorderLayout.CENTER);
        page.add(footer, BorderLayout.SOUTH);
        updateCount.run();
        dialog.setContentPane(page);
        dialog.getRootPane().setDefaultButton(apply);
        dialog.getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
                .put(KeyStroke.getKeyStroke("ESCAPE"), "cancelBirdStatuses");
        dialog.getRootPane().getActionMap().put("cancelBirdStatuses", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent event) { dialog.dispose(); }
        });
        GraphicsConfiguration screen = dialog.getGraphicsConfiguration();
        Rectangle bounds = screen.getBounds();
        Insets insets = Toolkit.getDefaultToolkit().getScreenInsets(screen);
        int width = Math.min(660, bounds.width - insets.left - insets.right);
        int height = Math.min(620, bounds.height - insets.top - insets.bottom);
        dialog.setMinimumSize(new Dimension(Math.min(550, width), Math.min(400, height)));
        dialog.setSize(width, height);
        dialog.setLocationRelativeTo(owner);
        SwingUtilities.invokeLater(search::requestFocusInWindow);
        dialog.setVisible(true);
    }

    private static String searchable(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
    }

    private record OptionRow(JPanel component, String searchText) { }
    private record OptionGroup(JPanel component, List<OptionRow> rows) { }

    private static final class ReadableText extends JTextArea {
        ReadableText(String text) {
            super(text);
            setEditable(false);
            setOpaque(false);
            setLineWrap(true);
            setWrapStyleWord(true);
            setFont(javax.swing.UIManager.getFont("Label.font"));
        }
        @Override public Dimension getPreferredSize() {
            int width = getWidth();
            if (width <= 0 && getParent() != null) {
                Insets insets = getParent().getInsets();
                width = getParent().getWidth() - insets.left - insets.right;
            }
            if (width <= 0) width = 430;
            super.setSize(width, Short.MAX_VALUE);
            return new Dimension(width, super.getPreferredSize().height);
        }
        @Override public Dimension getMinimumSize() { return new Dimension(0, getPreferredSize().height); }
    }
}
