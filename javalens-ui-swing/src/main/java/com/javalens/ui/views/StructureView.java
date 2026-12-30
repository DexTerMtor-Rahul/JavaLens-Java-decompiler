package com.javalens.ui.views;

import com.javalens.index.Flags;
import com.javalens.index.Signatures;
import com.javalens.index.Sym;
import com.javalens.ui.App;
import com.javalens.ui.Ui;
import com.javalens.ui.common.editor.Members;
import com.javalens.ui.editor.ClassEditor;
import com.javalens.ui.icons.Icons;
import com.javalens.ui.theme.Theme;
import com.javalens.ui.util.ContextMenus;

import javax.swing.DefaultListModel;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.ListCellRenderer;
import javax.swing.ListSelectionModel;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Font;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;

/** Members of the class in the current editor, synced with the caret. */
public final class StructureView extends JPanel {
    private final DefaultListModel<Members.Line> model = new DefaultListModel<>();
    private final JList<Members.Line> list = new JList<>(model);
    private final App app;
    private ClassEditor editor;
    private boolean syncing;

    public StructureView(App app) {
        super(new BorderLayout());
        this.app = app;
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setCellRenderer(new Renderer());
        list.setFixedCellHeight(Theme.ROW_HEIGHT);
        Ui.installHover(list);
        list.setBorder(Ui.pad(4, 0, 4, 0));
        list.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (javax.swing.SwingUtilities.isLeftMouseButton(e)) {
                    navigate();
                }
            }
        });
        ContextMenus.install(list, this::menu);
        list.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_ENTER) {
                    navigate();
                }
            }
        });
        JScrollPane sp = new JScrollPane(list);
        sp.setBorder(null);
        add(sp, BorderLayout.CENTER);
    }

    private JPopupMenu menu() {
        Members.Line m = list.getSelectedValue();
        if (m == null) {
            return null;
        }
        Sym s = m.sym();
        JPopupMenu p = new JPopupMenu();
        p.add(ContextMenus.item("Go To", this::navigate));
        p.add(ContextMenus.item("Find Usages of " + s.name(), () -> app.findUsages(s)));
        if (s.kind().isMethod()) {
            p.add(ContextMenus.item("Call Hierarchy", () -> app.showCallHierarchy(s)));
        }
        if (s.kind().isType()) {
            p.add(ContextMenus.item("Type Hierarchy", () -> app.showTypeHierarchy(s.owner())));
        }
        p.addSeparator();
        p.add(ContextMenus.item("Copy Name", () -> copy(s.kind().isType() ? Signatures.javaName(s.owner()) : s.name())));
        p.add(ContextMenus.item("Copy Qualified Name", () -> copy(Signatures.qualified(s))));
        return p;
    }

    private static void copy(String text) {
        java.awt.Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new java.awt.datatransfer.StringSelection(text), null);
    }

    public JList<Members.Line> memberList() {
        return list;
    }

    private void navigate() {
        Members.Line m = list.getSelectedValue();
        if (m != null && editor != null && !syncing) {
            editor.goToLine(m.line());
            editor.focusEditor();
        }
    }

    /** Shows the members of {@code e} (null clears). */
    public void show(ClassEditor e) {
        this.editor = e;
        model.clear();
        if (e != null) {
            e.members().forEach(model::addElement);
            caretMoved(e.caretLine());
        }
    }

    public void caretMoved(int line) {
        if (editor == null) {
            return;
        }
        Members.Line m = editor.memberAt(line);
        syncing = true;
        try {
            if (m == null) {
                list.clearSelection();
            } else {
                list.setSelectedValue(m, true);
            }
        } finally {
            syncing = false;
        }
    }

    private static final class Renderer extends Ui.RowLabel implements ListCellRenderer<Members.Line> {
        Renderer() {
            setIconTextGap(8);
        }

        @Override
        public Component getListCellRendererComponent(JList<? extends Members.Line> l, Members.Line v,
                                                      int index, boolean selected, boolean focus) {
            Sym s = v.sym();
            boolean nested = s.kind().isType() && Flags.has(s.flags(), Flags.NESTED);
            setFill(Ui.rowFill(l, index, selected));
            int indent = s.kind().isType() ? (nested ? 24 : 12) : 32;
            setBorder(Ui.pad(0, indent, 0, 8));
            setFont(Theme.uiFont(Font.PLAIN, Theme.FONT_BODY));
            setIcon(Icons.kind(s.kind(), s.flags()));
            String name = s.kind().isType() ? s.name() : Signatures.nameWithParams(s);
            String type = Signatures.typeSuffix(s);
            String muted = Ui.hex(Ui.rowMuted(fill));
            setText("<html>" + Ui.html(name) + (type.isEmpty() ? "" : " &nbsp;<font color='" + muted + "'>" + Ui.html(type)
                    + "</font>") + "</html>");
            setForeground(Theme.p().text());
            return this;
        }
    }
}
