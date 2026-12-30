package com.javalens.ui.views;

import com.formdev.flatlaf.FlatClientProperties;
import com.javalens.core.TaskScheduler;
import com.javalens.index.Signatures;
import com.javalens.index.Sym;
import com.javalens.index.SymbolKind;
import com.javalens.ui.App;
import com.javalens.ui.Ui;
import com.javalens.ui.icons.Icons;
import com.javalens.ui.theme.Theme;

import javax.swing.DefaultListModel;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.ListCellRenderer;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Font;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;
import java.util.Locale;

/** Every string constant in the workspace, filterable; double-click jumps to the use. */
public final class StringsView extends JPanel {
    private final App app;
    private final JTextField filter = new JTextField();
    private final JCheckBox libs = new JCheckBox("Libraries");
    private final DefaultListModel<Sym> model = new DefaultListModel<>();
    private final JList<Sym> list = new JList<>(model);
    private final JLabel count = Ui.muted("");
    private List<Sym> all = List.of();

    public StringsView(App app) {
        super(new BorderLayout());
        this.app = app;
        filter.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Filter strings");
        filter.putClientProperty(FlatClientProperties.TEXT_FIELD_LEADING_ICON, Icons.get("filter"));
        filter.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                apply();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                apply();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                apply();
            }
        });
        libs.setFocusable(false);
        libs.addActionListener(e -> reload());
        JPanel top = new JPanel(new BorderLayout(8, 0));
        top.setBorder(Ui.pad(0, 12, 8, 12));
        top.add(filter, BorderLayout.CENTER);
        top.add(libs, BorderLayout.EAST);
        add(top, BorderLayout.NORTH);
        list.setCellRenderer(new Renderer());
        list.setFixedCellHeight(Theme.ROW_HEIGHT);
        Ui.installHover(list);
        list.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (javax.swing.SwingUtilities.isLeftMouseButton(e) && e.getClickCount() == 2 && list.getSelectedValue() != null) {
                    openString(list.getSelectedValue());
                }
            }
        });
        com.javalens.ui.util.ContextMenus.install(list, () -> {
            Sym s = list.getSelectedValue();
            if (s == null) {
                return null;
            }
            javax.swing.JPopupMenu m = new javax.swing.JPopupMenu();
            m.add(com.javalens.ui.util.ContextMenus.item("Open", () -> openString(s)));
            m.add(com.javalens.ui.util.ContextMenus.item("Find Usages of This String", () -> app.findUsages(s)));
            m.add(com.javalens.ui.util.ContextMenus.item("Find in Files…", () -> app.findInFiles(s.name(), null)));
            m.addSeparator();
            m.add(com.javalens.ui.util.ContextMenus.item("Copy Value", () -> java.awt.Toolkit.getDefaultToolkit().getSystemClipboard()
                    .setContents(new java.awt.datatransfer.StringSelection(s.name()), null)));
            return m;
        });
        JScrollPane sp = new JScrollPane(list);
        sp.setBorder(null);
        add(sp, BorderLayout.CENTER);
        count.setBorder(Ui.pad(4, 12, 4, 12));
        add(count, BorderLayout.SOUTH);
    }

    private void openString(Sym s) {
        Sym t = s.enclosingType();
        if (t != null) {
            app.openClassAtOriginalLine(t.outerClass(), s.archive().archive(), s.line());
        }
    }

    /** Reloads from the current index. */
    public void reload() {
        boolean withLibs = libs.isSelected();
        app.lens().scheduler().submit(TaskScheduler.Priority.SEARCH,
                        () -> app.lens().workspace().index().allOfKind(SymbolKind.STRING, 200_000, withLibs))
                .thenAccept(l -> SwingUtilities.invokeLater(() -> {
                    all = l;
                    apply();
                }));
    }

    private void apply() {
        String f = filter.getText().toLowerCase(Locale.ROOT);
        model.clear();
        int shown = 0;
        for (Sym s : all) {
            if (f.isEmpty() || s.name().toLowerCase(Locale.ROOT).contains(f)) {
                if (shown++ < 5000) {
                    model.addElement(s);
                }
            }
        }
        count.setText(shown + " of " + all.size() + " strings");
    }

    private static final class Renderer extends Ui.RowLabel implements ListCellRenderer<Sym> {
        Renderer() {
            setIconTextGap(8);
        }

        @Override
        public Component getListCellRendererComponent(JList<? extends Sym> l, Sym s, int i, boolean sel, boolean f) {
            setFill(Ui.rowFill(l, i, sel));
            setBorder(Ui.pad(0, 12, 0, 8));
            setIcon(Icons.kind(SymbolKind.STRING));
            setFont(Theme.codeFont().deriveFont(Theme.codeFont().getSize2D() - 1f));
            String muted = Ui.hex(Ui.rowMuted(fill));
            String green = Ui.hex(Theme.p().synString());
            String v = s.name().length() > 120 ? s.name().substring(0, 120) + "…" : s.name();
            setText("<html><font color='" + green + "'>\"" + Ui.html(v) + "\"</font> &nbsp;<font face='"
                    + Theme.uiFont(Font.PLAIN, 12).getFamily() + "' color='" + muted + "'>" + Ui.html(Signatures.simpleTypeName(s.owner()))
                    + (s.line() > 0 ? " · line " + s.line() : "") + "</font></html>");
            setForeground(Theme.p().text());
            return this;
        }
    }
}
