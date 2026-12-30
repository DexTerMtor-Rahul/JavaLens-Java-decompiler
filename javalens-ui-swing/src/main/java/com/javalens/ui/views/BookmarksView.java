package com.javalens.ui.views;

import com.javalens.core.BookmarkStore;
import com.javalens.core.BookmarkStore.Bookmark;
import com.javalens.ui.App;
import com.javalens.ui.Ui;
import com.javalens.ui.icons.Icons;
import com.javalens.ui.theme.Theme;
import com.javalens.ui.util.ContextMenus;

import javax.swing.DefaultListModel;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.ListCellRenderer;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Font;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;
import java.util.function.BiConsumer;

/** Bookmarked lines from the {@link BookmarkStore} (F11 or a click in the gutter toggles one). */
public final class BookmarksView extends JPanel {

    private final DefaultListModel<Bookmark> model = new DefaultListModel<>();
    private final JList<Bookmark> list = new JList<>(model);
    private final BookmarkStore store;

    public BookmarksView(App app, BookmarkStore store, BiConsumer<String, Integer> open) {
        super(new BorderLayout());
        this.store = store;
        store.addListener(() -> Ui.edt(this::reload));
        reload();
        list.setCellRenderer(new Renderer());
        list.setFixedCellHeight(Theme.ROW_HEIGHT);
        Ui.installHover(list);
        list.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (javax.swing.SwingUtilities.isLeftMouseButton(e) && e.getClickCount() == 2 && list.getSelectedValue() != null) {
                    open.accept(list.getSelectedValue().key(), list.getSelectedValue().line());
                }
            }
        });
        ContextMenus.install(list, () -> {
            Bookmark b = list.getSelectedValue();
            if (b == null) {
                return null;
            }
            javax.swing.JPopupMenu m = new javax.swing.JPopupMenu();
            m.add(ContextMenus.item("Open", () -> open.accept(b.key(), b.line())));
            m.add(ContextMenus.item("Copy Line", () -> java.awt.Toolkit.getDefaultToolkit().getSystemClipboard()
                    .setContents(new java.awt.datatransfer.StringSelection(b.text().strip()), null)));
            m.addSeparator();
            m.add(ContextMenus.item("Remove", () -> store.remove(b)));
            m.add(ContextMenus.item("Remove All Bookmarks", () -> List.copyOf(store.all()).forEach(store::remove)));
            return m;
        });
        list.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                Bookmark b = list.getSelectedValue();
                if (b == null) {
                    return;
                }
                if (e.getKeyCode() == KeyEvent.VK_ENTER) {
                    open.accept(b.key(), b.line());
                } else if (e.getKeyCode() == KeyEvent.VK_DELETE) {
                    store.remove(b);
                }
            }
        });
        JScrollPane sp = new JScrollPane(list);
        sp.setBorder(null);
        add(sp, BorderLayout.CENTER);
        JLabel hint = Ui.muted("F11 or a click in the gutter toggles a bookmark · Delete removes");
        hint.setBorder(Ui.pad(6, 12, 6, 12));
        add(hint, BorderLayout.SOUTH);
    }

    private void reload() {
        Bookmark sel = list.getSelectedValue();
        model.clear();
        store.all().forEach(model::addElement);
        if (sel != null) {
            list.setSelectedValue(sel, false);
        }
    }
    private static final class Renderer extends Ui.RowLabel implements ListCellRenderer<Bookmark> {
        Renderer() {
            setIconTextGap(8);
        }

        @Override
        public Component getListCellRendererComponent(JList<? extends Bookmark> l, Bookmark b, int i, boolean sel, boolean f) {
            setFill(Ui.rowFill(l, i, sel));
            setBorder(Ui.pad(0, 12, 0, 8));
            setIcon(Icons.get("bookmark"));
            setFont(Theme.uiFont(Font.PLAIN, Theme.FONT_BODY));
            String muted = Ui.hex(Ui.rowMuted(fill));
            setText("<html>" + Ui.html(b.title()) + ":" + b.line() + " &nbsp;<font color='" + muted + "'>"
                    + Ui.html(b.text().length() > 60 ? b.text().substring(0, 60) + "…" : b.text()) + "</font></html>");
            setForeground(Theme.p().text());
            return this;
        }
    }
}
