package com.javalens.ui.compare;

import com.formdev.flatlaf.FlatClientProperties;
import com.javalens.api.decompile.DecompilerEngine;
import com.javalens.api.vfs.Entry;
import com.javalens.core.RecompileCheck;
import com.javalens.core.SourceDocument;
import com.javalens.core.TaskScheduler;
import com.javalens.ui.App;
import com.javalens.ui.Ui;
import com.javalens.ui.common.compare.Output;
import com.javalens.ui.editor.CodeArea;
import com.javalens.ui.editor.SourceView;
import com.javalens.ui.icons.Icons;
import com.javalens.ui.theme.Theme;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.RenderingHints;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Compare engines: up to three panes (any engine or bytecode) side by side, scroll-synced by
 * line map, with differing statements tinted and a frame inspector for the bytecode pane.
 */
public final class CompareView extends JPanel {
    private final App app;
    private final Entry entry;
    private final String title;
    private final Pane[] panes;
    private final JCheckBox syncScroll = new JCheckBox("Sync scroll by line map", true);
    private final JCheckBox highlight = new JCheckBox("Highlight differences", true);
    private final JLabel statusLeft = new JLabel(" ");
    private boolean syncing;
    private List<Integer> diffOriginalLines = List.of();
    private int diffCursor = -1;

    public CompareView(App app, SourceDocument doc, int sourceLine, Runnable close) {
        super(new BorderLayout());
        this.app = app;
        this.entry = doc.entry();
        String method = methodAt(doc, sourceLine);
        this.title = "Compare engines: " + doc.simpleName() + (method == null ? "" : "." + method);

        // Title bar
        JPanel bar = new JPanel(new BorderLayout());
        bar.setBorder(BorderFactory.createCompoundBorder(Ui.bottomLine(), Ui.pad(8, 16, 8, 16)));
        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        left.setOpaque(false);
        left.add(logo());
        JLabel crumb = new JLabel("<html><b>" + Ui.html(doc.archive().outermost().name()) + "</b> &nbsp;<font color='"
                + Ui.hex(Theme.p().textFaint()) + "'>›</font>&nbsp; " + Ui.html("Compare engines: ") + "<font face='JetBrains Mono'>"
                + Ui.html(doc.simpleName() + (method == null ? "" : "." + method)) + "</font></html>");
        crumb.setFont(Theme.uiFont(Font.PLAIN, 15));
        left.add(crumb);
        bar.add(left, BorderLayout.CENTER);
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 14, 0));
        right.setOpaque(false);
        syncScroll.setFocusable(false);
        highlight.setFocusable(false);
        syncScroll.setFont(Theme.uiFont(Font.PLAIN, 14));
        highlight.setFont(Theme.uiFont(Font.PLAIN, 14));
        highlight.addActionListener(e -> recomputeDiffs());
        JButton closeBtn = new JButton("Close compare");
        closeBtn.setFont(Theme.uiFont(Font.PLAIN, 14));
        closeBtn.addActionListener(e -> close.run());
        right.add(syncScroll);
        right.add(highlight);
        right.add(closeBtn);
        JPanel buttons = new JPanel();
        buttons.setOpaque(false);
        buttons.putClientProperty(FlatClientProperties.FULL_WINDOW_CONTENT_BUTTONS_PLACEHOLDER, "win");
        JPanel east = new JPanel(new BorderLayout());
        east.setOpaque(false);
        east.add(right, BorderLayout.CENTER);
        east.add(buttons, BorderLayout.EAST);
        bar.add(east, BorderLayout.EAST);
        bar.putClientProperty(FlatClientProperties.COMPONENT_TITLE_BAR_CAPTION, true);
        left.putClientProperty(FlatClientProperties.COMPONENT_TITLE_BAR_CAPTION, true);
        add(bar, BorderLayout.NORTH);

        // Panes: default engine, first other Java engine, bytecode
        List<String> engines = new ArrayList<>();
        engines.add(doc.engineId().equals("bytecode") ? app.engine() : doc.engineId());
        for (DecompilerEngine e : app.lens().engines().javaEngines()) {
            if (!engines.contains(e.id())) {
                engines.add(e.id());
                break;
            }
        }
        engines.add("bytecode");
        JPanel grid = new JPanel(new GridLayout(1, engines.size(), 1, 0));
        grid.setBackground(Theme.p().border());
        panes = new Pane[engines.size()];
        for (int i = 0; i < engines.size(); i++) {
            panes[i] = new Pane(i, engines.get(i));
            grid.add(panes[i]);
        }
        add(grid, BorderLayout.CENTER);

        // Status bar
        JPanel status = new JPanel(new BorderLayout());
        status.setBorder(BorderFactory.createCompoundBorder(Ui.topLine(), Ui.pad(6, 16, 6, 16)));
        statusLeft.setFont(Theme.uiFont(Font.PLAIN, 13));
        statusLeft.setForeground(Theme.p().textMuted());
        status.add(statusLeft, BorderLayout.WEST);
        JLabel hint = Ui.muted("Changed lines tinted · Alt+Down next difference");
        hint.setFont(Theme.uiFont(Font.PLAIN, 13));
        status.add(hint, BorderLayout.EAST);
        add(status, BorderLayout.SOUTH);

        getInputMap(WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, KeyEvent.ALT_DOWN_MASK), "next-diff");
        getActionMap().put("next-diff", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                nextDifference(1);
            }
        });
        getInputMap(WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(KeyEvent.VK_UP, KeyEvent.ALT_DOWN_MASK), "prev-diff");
        getActionMap().put("prev-diff", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                nextDifference(-1);
            }
        });
        getInputMap(WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "close");
        getActionMap().put("close", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                close.run();
            }
        });

        // Declarations have no line-map entry: focus the first mapped statement at or after the caret.
        Output shown = new Output(doc);
        int focusOriginal = shown.originalOf(shown.mappedFrom(sourceLine));
        for (Pane p : panes) {
            p.load(focusOriginal);
        }
    }

    public String title() {
        return title;
    }

    private static JComponent logo() {
        return new JLabel(com.javalens.ui.theme.Branding.markIcon(28));
    }

    static String methodAt(SourceDocument doc, int line) {
        String[] lines = doc.lines();
        Pattern p = Pattern.compile("^\\s+(?:[\\w<>\\[\\],.?@]+\\s+)+([\\w$]+)\\s*\\(");
        for (int i = Math.min(line, lines.length) - 1; i >= 0; i--) {
            Matcher m = p.matcher(lines[i]);
            if (m.find() && !lines[i].contains("=") && !lines[i].strip().startsWith("return")
                    && !lines[i].strip().startsWith("new ")) {
                return m.group(1);
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ sync

    private void scrolled(Pane from) {
        if (syncing || !syncScroll.isSelected() || from.doc == null) {
            return;
        }
        syncing = true;
        try {
            int top = from.view.topSourceLine();
            for (Pane p : panes) {
                int line = p == from || p.doc == null ? 0 : p.output.beside(from.output, top);
                if (line > 0) {
                    p.view.setTopSourceLine(line);
                }
            }
        } finally {
            syncing = false;
        }
    }

    private void caretMoved(Pane from, int line) {
        if (syncing || from.doc == null) {
            return;
        }
        int orig = from.output.originalOf(line);
        if (orig <= 0) {
            return;
        }
        syncing = true;
        try {
            String bytecodeLabel = "";
            for (Pane p : panes) {
                if (p.doc == null) {
                    continue;
                }
                int out = p.output.lineOf(orig);
                if (p != from && out > 0) {
                    p.view.setCaretSourceLine(out, false);
                }
                if (!p.doc.java() && out > 0) {
                    bytecodeLabel = p.output.labelAt(out);
                }
                p.updateFrame();
            }
            statusLeft.setText("Source line " + orig + " ↔ bytecode " + bytecodeLabel + " (LINENUMBER " + orig + ")");
        } finally {
            syncing = false;
        }
    }

    // ------------------------------------------------------------------ differences

    /** Finds the differences of what is shown now. Without two Java outputs there are none, also not those of before. */
    void recomputeDiffs() {
        Pane a = panes[0];
        Pane b = panes.length > 1 && panes[1].doc != null && panes[1].doc.java() ? panes[1] : null;
        for (Pane p : panes) {
            p.view.tintLines(List.of());
        }
        diffOriginalLines = a.doc == null || b == null || !a.doc.java() ? List.of() : Output.differences(a.output, b.output);
        diffCursor = -1;
        if (a.doc == null || b == null || !a.doc.java()) {
            return;
        }
        int n = diffOriginalLines.size();
        b.setBadge(n == 0 ? "Identical" : n + (n == 1 ? " difference" : " differences"), n > 0);
        if (!highlight.isSelected()) {
            return;
        }
        for (Pane p : panes) {
            if (p.doc != null && p.doc.java()) {
                p.view.tintLines(p.output.linesOf(diffOriginalLines).stream().map(l -> l + 1).boxed().toList());
            }
        }
    }

    List<Integer> differences() {
        return diffOriginalLines;
    }

    private void nextDifference(int dir) {
        if (diffOriginalLines.isEmpty() || panes[0].doc == null) {
            return;
        }
        diffCursor = Math.floorMod(diffCursor + dir, diffOriginalLines.size());
        int orig = diffOriginalLines.get(diffCursor);
        int out = panes[0].output.lineOf(orig);
        panes[0].view.setCaretSourceLine(out, true);
        caretMoved(panes[0], out);
        scrolled(panes[0]);
    }

    // ------------------------------------------------------------------ pane

    private final class Pane extends JPanel {
        final int index;
        String engineId;
        final SourceView view;
        SourceDocument doc;
        Output output;
        final JButton engineButton = new JButton();
        final JLabel meta = new JLabel();
        final JPanel badgeHolder = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        final JLabel frameTitle = new JLabel();
        final JLabel frameBody = new JLabel();
        final JPanel frameCard;
        byte[] classBytes;

        Pane(int index, String engineId) {
            super(new BorderLayout());
            this.index = index;
            this.engineId = engineId;
            this.view = new SourceView(engineId.equals("bytecode") ? CodeArea.STYLE_BYTECODE : CodeArea.STYLE_JAVA);
            view.area().disallowFolding(); // panes scroll in step by source line
            view.disallowMinimap();
            view.onContextMenu((e, off, hint) -> com.javalens.ui.util.ContextMenus.textMenu(view.area())
                    .show(e.getComponent(), e.getX(), e.getY()));
            JPanel header = new JPanel(new BorderLayout());
            header.setBorder(BorderFactory.createCompoundBorder(Ui.bottomLine(), Ui.pad(8, 12, 8, 12)));
            JPanel l = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
            l.setOpaque(false);
            engineButton.setIcon(Icons.get("chevron-down", 12));
            engineButton.setHorizontalTextPosition(JButton.LEADING);
            engineButton.setFont(Theme.uiFont(Font.BOLD, 15));
            engineButton.putClientProperty(FlatClientProperties.STYLE, "arc:8; margin:3,10,3,8");
            engineButton.setFocusable(false);
            engineButton.addActionListener(e -> chooseEngine());
            meta.setFont(Theme.uiFont(Font.PLAIN, 14));
            meta.setForeground(Theme.p().textMuted());
            l.add(engineButton);
            l.add(meta);
            header.add(l, BorderLayout.WEST);
            badgeHolder.setOpaque(false);
            header.add(badgeHolder, BorderLayout.EAST);
            add(header, BorderLayout.NORTH);
            add(view, BorderLayout.CENTER);

            frameCard = new JPanel(new BorderLayout(0, 6)) {
                @Override
                protected void paintComponent(Graphics g) {
                    Graphics2D g2 = (Graphics2D) g.create();
                    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    g2.setColor(Theme.p().panelBg());
                    g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 12, 12);
                    g2.setColor(Theme.p().border());
                    g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 12, 12);
                    g2.dispose();
                }
            };
            frameCard.setOpaque(false);
            frameCard.setBorder(Ui.pad(12, 14, 12, 14));
            frameTitle.setFont(Theme.uiFont(Font.BOLD, 14));
            frameBody.setFont(Theme.uiFont(Font.PLAIN, 14));
            frameBody.setForeground(Theme.p().textMuted());
            frameCard.add(frameTitle, BorderLayout.NORTH);
            frameCard.add(frameBody, BorderLayout.CENTER);
            if (engineId.equals("bytecode")) {
                JPanel south = new JPanel(new BorderLayout());
                south.setBackground(Theme.p().editorBg());
                south.setBorder(Ui.pad(8, 12, 12, 12));
                south.add(frameCard, BorderLayout.CENTER);
                add(south, BorderLayout.SOUTH);
                frameCard.setVisible(false);
            }
            view.onCaretLine(line -> caretMoved(this, line));
            view.scrollPane().getVerticalScrollBar().addAdjustmentListener(e -> scrolled(this));
            view.area().addCaretListener(e -> updateFrame());
            updateHeader();
        }

        void updateHeader() {
            DecompilerEngine e = app.lens().engines().byId(engineId).orElse(null);
            engineButton.setText(e == null ? engineId : e.displayName());
            String role = index == 0 ? "Default" : engineId.equals("bytecode") ? "ASM" : "Fallback";
            String time = doc == null ? "…" : engineId.equals("bytecode") ? "exact" : (doc.fromCache() ? "cached" : doc.millis() + " ms");
            meta.setText(role + " · " + time);
        }

        void setBadge(String text, boolean warn) {
            badgeHolder.removeAll();
            JComponent pill = Ui.pill(text, () -> warn ? Theme.p().warnFg() : Theme.p().successFg(),
                    () -> warn ? Theme.p().warnBg() : Theme.p().successBg());
            pill.setFont(Theme.uiFont(Font.PLAIN, 13));
            badgeHolder.add(pill);
            badgeHolder.revalidate();
            badgeHolder.repaint();
        }

        void setMetaRight(String text) {
            badgeHolder.removeAll();
            JLabel l = Ui.muted(text);
            l.setFont(Theme.uiFont(Font.PLAIN, 14));
            badgeHolder.add(l);
            badgeHolder.revalidate();
        }

        void chooseEngine() {
            JPopupMenu m = new JPopupMenu();
            for (DecompilerEngine e : app.lens().engines().all()) {
                JMenuItem it = new javax.swing.JRadioButtonMenuItem(e.displayName(), e.id().equals(engineId));
                it.addActionListener(a -> {
                    engineId = e.id();
                    view.area().setSyntaxEditingStyle(e.producesJava() ? CodeArea.STYLE_JAVA : CodeArea.STYLE_BYTECODE);
                    load(0);
                });
                m.add(it);
            }
            m.show(engineButton, 0, engineButton.getHeight());
        }

        void load(int focusOriginal) {
            doc = null;
            output = null;
            updateHeader();
            view.setContent("// " + engineId + " …", List.of());
            badgeHolder.removeAll();
            recomputeDiffs();
            app.lens().scheduler().submit(TaskScheduler.Priority.DECOMPILE, () -> app.lens().sources().decompileWith(entry, engineId))
                    .whenComplete((d, err) -> SwingUtilities.invokeLater(() -> {
                        if (err != null) {
                            Throwable c = err.getCause() != null ? err.getCause() : err;
                            view.setContent("// " + engineId + " failed: " + c, List.of());
                            setBadge("Failed", true);
                            return;
                        }
                        doc = d;
                        output = new Output(d);
                        view.setContent(d.text(), List.of());
                        updateHeader();
                        if (focusOriginal > 0) {
                            int out = output.lineOf(focusOriginal);
                            if (out > 0) {
                                syncing = true;
                                view.setCaretSourceLine(out, true);
                                syncing = false;
                            }
                        }
                        if (d.java()) {
                            checkRecompile(d);
                        } else {
                            loadBytes();
                        }
                        recomputeDiffs();
                    }));
        }

        void checkRecompile(SourceDocument d) {
            if (index != 0) {
                return;
            }
            app.lens().scheduler().submit(TaskScheduler.Priority.NAVIGATE,
                            () -> RecompileCheck.check(app.lens().workspace(), d.archive(), d.internalName(), d.text()))
                    .thenAccept(r -> SwingUtilities.invokeLater(() -> {
                        if (doc != d || !r.available()) {
                            return;
                        }
                        setBadge(r.ok() ? "Recompiles" : r.errors() + (r.errors() == 1 ? " compile error" : " compile errors"), !r.ok());
                        if (!r.ok()) {
                            badgeHolder.setToolTipText("<html>" + Ui.html(String.join("\n", r.messages())).replace("\n", "<br>") + "</html>");
                        }
                    }));
        }

        void loadBytes() {
            app.lens().scheduler().submit(TaskScheduler.Priority.DECOMPILE, () -> entry.open().readAll())
                    .thenAccept(b -> SwingUtilities.invokeLater(() -> {
                        classBytes = b;
                        updateFrame();
                    }));
        }

        void updateFrame() {
            if (!engineId.equals("bytecode") || doc == null || classBytes == null) {
                return;
            }
            int line = view.caretSourceLine();
            String[] lines = doc.lines();
            if (line < 1 || line > lines.length) {
                return;
            }
            String l = lines[line - 1];
            String text = doc.text();
            int start = 0;
            for (int i = 0; i < line - 1; i++) {
                start += lines[i].length() + 1;
            }
            var fi = com.javalens.ui.common.editor.Frames.frameAt(text, classBytes, start, l.strip());
            var mf = com.javalens.ui.common.editor.Frames.methodAt(text, classBytes, start);
            if (mf != null) {
                setMetaRight("max stack " + mf.maxStack() + " · locals " + mf.maxLocals());
            }
            if (fi == null) {
                frameCard.setVisible(false);
                return;
            }
            frameTitle.setText("<html>Frame at <font face='JetBrains Mono'>" + Ui.html(fi.insn()) + "</font></html>");
            frameBody.setText("<html>Locals: " + Ui.html(fi.locals()) + "<br>Stack: " + Ui.html(fi.stack()) + "</html>");
            frameCard.setVisible(true);
            frameCard.revalidate();
        }
    }
}
