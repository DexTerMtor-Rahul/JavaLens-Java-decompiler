package com.javalens.ui.shell;

import com.formdev.flatlaf.FlatClientProperties;
import com.javalens.ui.Ui;
import com.javalens.ui.editor.SourceView;
import com.javalens.ui.icons.Icons;
import com.javalens.ui.theme.Theme;

import javax.swing.AbstractAction;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.BorderLayout;
import java.awt.Font;
import java.awt.Point;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;

/**
 * Ctrl+G: a small popup at the top of the editor. Accepts {@code line} or {@code line:column},
 * previews the position while typing, jumps on Enter and restores the original position on
 * Escape or when it loses focus.
 */
public final class GoToLinePopup {
    private GoToLinePopup() {
    }

    /** {@code onJump} runs before and after a committed jump (navigation history). */
    public static void show(JFrame owner, JComponent anchor, SourceView view, Runnable onJump) {
        JDialog d = new JDialog(owner, false);
        d.setUndecorated(true);
        int origLine = view.caretSourceLine();
        int origTop = view.topSourceLine();
        int[] caret = view.caretInfo();
        int lines = view.sourceLineCount();
        boolean[] committed = {false};

        JPanel root = new JPanel(new BorderLayout(10, 0));
        root.setBorder(javax.swing.BorderFactory.createCompoundBorder(Ui.outline(), Ui.pad(8, 10, 8, 12)));
        root.setBackground(Theme.p().elevated());
        JTextField field = new JTextField(16);
        field.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Line or line:column");
        field.putClientProperty(FlatClientProperties.TEXT_FIELD_LEADING_ICON, Icons.get("list", Icons.Tone.MUTED));
        field.putClientProperty(FlatClientProperties.STYLE, "background: $Panel.background");
        JLabel hint = Ui.muted(String.format("Line %d:%d of %,d", caret[0], caret[1], lines));
        hint.setFont(Theme.uiFont(Font.PLAIN, Theme.FONT_CAPTION));
        root.add(field, BorderLayout.CENTER);
        root.add(hint, BorderLayout.EAST);
        d.setContentPane(root);

        Runnable preview = () -> {
            int[] lc = parse(field.getText(), lines);
            if (lc != null) {
                view.setCaret(lc[0], lc[1], true);
                hint.setForeground(Theme.p().textMuted());
                hint.setText(String.format("Line %d of %,d", lc[0], lines));
            } else if (!field.getText().isBlank()) {
                hint.setForeground(Theme.p().errorFg());
                hint.setText(String.format("1 – %,d", lines));
            }
        };
        field.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                preview.run();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                preview.run();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                preview.run();
            }
        });
        Runnable restore = () -> {
            view.setCaretSourceLine(origLine, false);
            view.setTopSourceLine(origTop);
        };
        bind(field, KeyEvent.VK_ENTER, () -> {
            int[] lc = parse(field.getText(), lines);
            if (lc == null) {
                return;
            }
            committed[0] = true;
            d.dispose();
            // Record where we were, jump, record where we are.
            restore.run();
            onJump.run();
            view.setCaret(lc[0], lc[1], true);
            onJump.run();
            view.area().requestFocusInWindow();
        });
        bind(field, KeyEvent.VK_ESCAPE, d::dispose);
        d.addWindowListener(new WindowAdapter() {
            @Override
            public void windowDeactivated(WindowEvent e) {
                d.dispose();
            }

            @Override
            public void windowClosed(WindowEvent e) {
                if (!committed[0]) {
                    restore.run();
                    view.area().requestFocusInWindow();
                }
            }
        });
        d.pack();
        Point p = anchor.getLocationOnScreen();
        d.setLocation(p.x + (anchor.getWidth() - d.getWidth()) / 2, p.y + 46); // just below the tab strip
        Ui.roundWindow(d);
        d.setVisible(true);
        field.requestFocusInWindow();
    }

    /** {@code [line, column]} (column 1 when absent), or null when not a line in range. */
    static int[] parse(String s, int lines) {
        String[] parts = s.strip().split("[:,\\s]+");
        try {
            int line = Integer.parseInt(parts[0]);
            int col = parts.length > 1 ? Math.max(1, Integer.parseInt(parts[1])) : 1;
            return line >= 1 && line <= lines ? new int[]{line, col} : null;
        } catch (NumberFormatException | ArrayIndexOutOfBoundsException e) {
            return null;
        }
    }

    private static void bind(JTextField f, int key, Runnable r) {
        f.getInputMap().put(KeyStroke.getKeyStroke(key, 0), "gl-" + key);
        f.getActionMap().put("gl-" + key, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                r.run();
            }
        });
    }
}
