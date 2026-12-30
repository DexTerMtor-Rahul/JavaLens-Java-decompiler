package com.javalens.ui.shell;

import com.formdev.flatlaf.FlatClientProperties;
import com.javalens.ui.Ui;
import com.javalens.ui.icons.Icons;
import com.javalens.ui.theme.Theme;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.Icon;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.ListCellRenderer;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Point;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/** Small filterable list popups: file structure (Ctrl+F12), recent files (Ctrl+E), target chooser. */
public final class Popups {
    private Popups() {
    }

    /** One row of a chooser. */
    public record Item<T>(Icon icon, String text, String muted, T value) {
    }

    /** Shows a filterable chooser centred on the frame; {@code onPick} runs with the chosen value. */
    public static <T> void choose(JFrame owner, String title, List<Item<T>> items, Consumer<T> onPick) {
        JDialog d = new JDialog(owner, false);
        d.setUndecorated(true);
        JPanel root = new JPanel(new BorderLayout());
        root.setBorder(Ui.outline());
        root.setBackground(Theme.p().elevated());
        JLabel t = Ui.label(title, Theme.uiSemibold(Theme.FONT_BODY), () -> Theme.p().text());
        t.setBorder(Ui.pad(10, 14, 8, 14));
        JTextField field = new JTextField();
        field.putClientProperty(FlatClientProperties.TEXT_FIELD_LEADING_ICON, Icons.get("search", Icons.Tone.MUTED));
        field.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Type to filter");
        field.putClientProperty(FlatClientProperties.STYLE, "background: $Panel.background");
        JPanel top = new JPanel(new BorderLayout());
        top.setOpaque(false);
        top.add(t, BorderLayout.NORTH);
        JPanel fw = new JPanel(new BorderLayout());
        fw.setOpaque(false);
        fw.setBorder(Ui.pad(0, 10, 8, 10));
        fw.add(field);
        top.add(fw, BorderLayout.SOUTH);
        root.add(top, BorderLayout.NORTH);
        DefaultListModel<Item<T>> model = new DefaultListModel<>();
        items.forEach(model::addElement);
        JList<Item<T>> list = new JList<>(model);
        list.setCellRenderer(new Renderer<>());
        list.setFixedCellHeight(Theme.ROW_HEIGHT);
        list.setBackground(Theme.p().elevated());
        list.putClientProperty(Ui.ALWAYS_ACTIVE, true); // focus stays in the filter field
        Ui.installHover(list);
        if (!model.isEmpty()) {
            list.setSelectedIndex(0);
        }
        JScrollPane sp = new JScrollPane(list);
        sp.setBorder(Ui.topLine());
        sp.setPreferredSize(new Dimension(620, Math.min(420, 12 + items.size() * Theme.ROW_HEIGHT)));
        sp.setViewportBorder(Ui.pad(4, 0, 4, 0));
        sp.getViewport().setBackground(Theme.p().elevated());
        root.add(sp, BorderLayout.CENTER);
        d.setContentPane(root);
        Runnable pick = () -> {
            Item<T> it = list.getSelectedValue();
            d.dispose();
            if (it != null) {
                onPick.accept(it.value());
            }
        };
        field.getDocument().addDocumentListener(new DocumentListener() {
            void apply() {
                String f = field.getText().toLowerCase(Locale.ROOT);
                model.clear();
                for (Item<T> i : items) {
                    if (f.isEmpty() || i.text().toLowerCase(Locale.ROOT).contains(f)
                            || com.javalens.index.query.CamelMatcher.match(field.getText(), i.text()) != null) {
                        model.addElement(i);
                    }
                }
                if (!model.isEmpty()) {
                    list.setSelectedIndex(0);
                }
            }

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
        bind(field, KeyEvent.VK_DOWN, () -> list.setSelectedIndex(Math.min(model.size() - 1, list.getSelectedIndex() + 1)));
        bind(field, KeyEvent.VK_UP, () -> list.setSelectedIndex(Math.max(0, list.getSelectedIndex() - 1)));
        bind(field, KeyEvent.VK_ENTER, pick);
        bind(field, KeyEvent.VK_ESCAPE, d::dispose);
        list.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                // Left click picks the row under the mouse (not the highlighted one); right click does nothing.
                int i = list.locationToIndex(e.getPoint());
                if (javax.swing.SwingUtilities.isLeftMouseButton(e) && i >= 0 && list.getCellBounds(i, i).contains(e.getPoint())) {
                    list.setSelectedIndex(i);
                    pick.run();
                }
            }
        });
        d.addWindowListener(new WindowAdapter() {
            @Override
            public void windowDeactivated(WindowEvent e) {
                d.dispose();
            }
        });
        d.pack();
        Point p = owner.getLocationOnScreen();
        d.setLocation(p.x + (owner.getWidth() - d.getWidth()) / 2, p.y + owner.getHeight() / 6);
        Ui.roundWindow(d);
        d.setVisible(true);
        field.requestFocusInWindow();
    }

    private static void bind(JComponent c, int key, Runnable r) {
        c.getInputMap().put(KeyStroke.getKeyStroke(key, 0), "p-" + key);
        c.getActionMap().put("p-" + key, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                r.run();
            }
        });
    }

    private static final class Renderer<T> extends Ui.RowLabel implements ListCellRenderer<Item<T>> {
        Renderer() {
            setIconTextGap(8);
        }

        @Override
        public Component getListCellRendererComponent(JList<? extends Item<T>> l, Item<T> v, int i, boolean sel, boolean f) {
            setFill(Ui.rowFill(l, i, sel));
            setBorder(Ui.pad(0, 14, 0, 14));
            setIcon(v.icon());
            setFont(Theme.uiFont(Font.PLAIN, Theme.FONT_BODY));
            setText("<html>" + Ui.html(v.text()) + (v.muted() == null ? "" : " &nbsp;<font color='"
                    + Ui.hex(Ui.rowMuted(fill)) + "'>" + Ui.html(v.muted()) + "</font>") + "</html>");
            setForeground(Theme.p().text());
            return this;
        }
    }
}
