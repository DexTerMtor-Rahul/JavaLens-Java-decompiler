package com.javalens.ui;

import com.javalens.core.WorkspaceListener;
import com.javalens.index.Sym;
import com.javalens.index.WorkspaceIndex;
import com.javalens.ui.editor.ClassEditor;

import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Optional;

/**
 * Drives the UI from {@code -Djavalens.demo=step;step;…} once indexing completes, for smoke tests
 * and screenshots without keyboard automation. Steps: {@code open:pkg/Cls},
 * {@code member:pkg/Cls#name}, {@code usages:pkg/Cls#name}, {@code search:text},
 * {@code compare}, {@code bytecode}, {@code settings:Page}, {@code find:text}, {@code wait:ms}.
 */
final class DemoScript {
    private final MainFrame frame;
    private final Deque<String> steps = new ArrayDeque<>();
    private boolean started;
    private String seenToast = "";

    private DemoScript(MainFrame frame, String script) {
        this.frame = frame;
        for (String s : script.split(";")) {
            if (!s.isBlank()) {
                steps.add(s.strip());
            }
        }
    }

    static void install(MainFrame frame) {
        String script = System.getProperty("javalens.demo");
        if (script == null || script.isBlank()) {
            return;
        }
        if (script.startsWith("@")) {
            // Steps from a file, one per line (lets steps contain spaces).
            try {
                script = String.join(";", java.nio.file.Files.readAllLines(java.nio.file.Path.of(script.substring(1))));
            } catch (java.io.IOException e) {
                frame.log("Demo script unreadable: " + e);
                return;
            }
        }
        DemoScript d = new DemoScript(frame, script);
        frame.lens().workspace().addListener(new WorkspaceListener() {
            @Override
            public void indexChanged(WorkspaceIndex index, boolean complete) {
                if (complete && !index.archives().isEmpty()) {
                    SwingUtilities.invokeLater(d::start);
                }
            }
        });
    }

    private void start() {
        if (started) {
            return;
        }
        started = true;
        next(800);
    }

    private void next(int delay) {
        Timer t = new Timer(delay, e -> run());
        t.setRepeats(false);
        t.start();
    }

    private void run() {
        String step = steps.poll();
        if (step == null) {
            return;
        }
        int colon = step.indexOf(':');
        String cmd = colon < 0 ? step : step.substring(0, colon);
        String arg = colon < 0 ? "" : step.substring(colon + 1);
        int delay = 1500;
        switch (cmd) {
            case "open" -> frame.openClassAtOriginalLine(arg, null, 0);
            case "member", "usages" -> {
                String[] p = arg.split("#", 2);
                Optional<Sym> s = frame.lens().workspace().index().findMember(p[0], p[1], null);
                if (s.isPresent()) {
                    frame.openSym(s.get());
                    if (cmd.equals("usages")) {
                        frame.findUsages(s.get());
                    }
                }
            }
            case "search" -> frame.searchEverywhere("All", arg);
            case "find" -> frame.openFind(arg);
            case "scroll" -> frame.scrollEditor(Integer.parseInt(arg));
            case "fold" -> frame.foldAll(!"none".equals(arg));
            case "editorMenu" -> SwingUtilities.invokeLater(frame::editorMenuAtCaret);
            case "closeSearch" -> frame.closeSearchEverywhere();
            // Later, so an action that opens a modal dialog (About) does not stall the script.
            case "action" -> SwingUtilities.invokeLater(() -> frame.runAction(arg));
            case "treeSel" -> System.out.println("DEMO tree selection " + frame.projectSelection());
            case "memory" -> {
                System.gc();
                Runtime rt = Runtime.getRuntime();
                System.out.println("DEMO heap used " + ((rt.totalMemory() - rt.freeMemory()) >> 20) + " MB of " + (rt.maxMemory() >> 20) + " MB");
            }
            case "theme" -> com.javalens.ui.theme.Theme.apply(com.javalens.ui.theme.Palette.byName(arg));
            // Modal: open it after this step returns, so the following steps keep running.
            case "settings" -> SwingUtilities.invokeLater(() -> frame.openSettings(arg.isEmpty() ? null : arg));
            case "compare" -> {
                if (frame.currentEditor() instanceof ClassEditor ce && ce.document() != null) {
                    System.out.println("DEMO compare at line " + ce.caretLine());
                    frame.compare(ce.document(), ce.caretLine());
                }
            }
            case "bytecode" -> {
                if (frame.currentEditor() instanceof ClassEditor ce) {
                    ce.setMode("Bytecode");
                }
            }
            case "wait" -> delay = Integer.parseInt(arg);
            case "shot" -> shot(arg);
            case "caret" -> System.out.println("DEMO caret=" + (frame.currentEditor() == null ? -1 : frame.currentEditor().caretLine()));
            case "actions" -> System.out.println("DEMO actions " + new java.util.TreeSet<>(frame.actionIds()));
            case "caretAt" -> caretAt(arg);
            case "rclick" -> SwingUtilities.invokeLater(frame::editorMenuAtCaret);
            case "menuDump" -> System.out.println("DEMO menu " + describe(menuAtCaret()));
            case "menuClick" -> menuClick(arg);
            case "toast" -> {
                String t = com.javalens.ui.shell.Toast.last();
                System.out.println("DEMO toast " + (t.equals(seenToast) ? "(none)" : t));
                seenToast = t;
            }
            case "source" -> {
                com.javalens.ui.editor.EditorTab t = frame.currentEditor();
                com.javalens.ui.editor.SourceView v = t == null ? null : t.activeView();
                if (v != null) {
                    try {
                        java.nio.file.Files.writeString(java.nio.file.Path.of(arg), v.area().getText());
                    } catch (java.io.IOException e) {
                        System.out.println("DEMO source failed " + e);
                    }
                }
            }
            case "clipboard" -> System.out.println("DEMO clipboard " + clipboard());
            case "findInFiles" -> frame.findInFiles(arg, null);
            case "waitIndex" -> {
                if (frame.lens().workspace().isIndexing()) {
                    steps.addFirst(step);
                    delay = 500;
                } else {
                    System.out.println("DEMO indexed");
                }
            }
            // Heap peak since the last heapReset (sum of the heap pools' peaks: an upper bound).
            case "heapReset" -> java.lang.management.ManagementFactory.getMemoryPoolMXBeans().forEach(
                    java.lang.management.MemoryPoolMXBean::resetPeakUsage);
            case "heapPeak" -> {
                long peak = 0;
                for (java.lang.management.MemoryPoolMXBean b : java.lang.management.ManagementFactory.getMemoryPoolMXBeans()) {
                    if (b.getType() == java.lang.management.MemoryType.HEAP) {
                        peak += b.getPeakUsage().getUsed();
                    }
                }
                System.out.println("DEMO heap peak " + (peak >> 20) + " MB");
            }
            // findOption case|word|regex|any=on|off
            case "findOption" -> {
                String[] kv = arg.split("=", 2);
                frame.findView().setTextOption(kv[0].strip(), kv.length < 2 || kv[1].strip().equals("on"));
            }
            case "findTip" -> System.out.println("DEMO findTip " + plain(String.valueOf(frame.findView().summaryLabel().getToolTipText())));
            case "waitFind" -> {
                if (frame.findView().isSearching()) {
                    steps.addFirst(step);
                    delay = 500;
                } else {
                    System.out.println("DEMO find " + plain(frame.findView().summaryLabel().getText()));
                }
            }
            case "pool" -> {
                String[] p = arg.split("\\|", 3);
                frame.searchPool(null); // shows the Find window in Search mode
                frame.findView().searchPool(p[0], p.length > 1 ? p[1] : null, p.length > 2 ? p[2] : null);
            }
            case "waitPool" -> {
                if (frame.findView().isPoolSearching()) {
                    steps.addFirst(step);
                    delay = 300;
                } else {
                    System.out.println("DEMO pool " + plain(frame.findView().summaryLabel().getText()));
                }
            }
            case "stopFind" -> frame.findView().stopTextSearch();
            case "findSummary" -> System.out.println("DEMO find " + plain(frame.findView().summaryLabel().getText()));
            case "scope" -> {
                com.javalens.api.vfs.Archive pick = null;
                for (com.javalens.api.vfs.Archive a : frame.lens().workspace().roots()) {
                    if (a.name().equalsIgnoreCase(arg)) {
                        pick = a;
                    }
                }
                frame.searchEverywhereDialog().setScope(pick);
                System.out.println("DEMO scope " + (pick == null ? "All archives" : pick.name()));
            }
            case "viewRclick" -> viewRclick(arg);
            case "popupDump" -> System.out.println("DEMO popup " + describe(com.javalens.ui.util.ContextMenus.lastShown()));
            case "popupClick" -> {
                javax.swing.JPopupMenu m = com.javalens.ui.util.ContextMenus.lastShown();
                boolean hit = false;
                if (m != null) {
                    m.setVisible(false);
                    for (java.awt.Component c : m.getComponents()) {
                        if (c instanceof javax.swing.JMenuItem i && i.getText().startsWith(arg)) {
                            System.out.println("DEMO popupClick " + i.getText() + (i.isEnabled() ? "" : " (disabled)"));
                            if (i.isEnabled()) {
                                i.doClick(0);
                            }
                            hit = true;
                            break;
                        }
                    }
                }
                if (!hit) {
                    System.out.println("DEMO popupClick " + arg + " not found");
                }
            }
            case "popupClose" -> {
                if (com.javalens.ui.util.ContextMenus.lastShown() != null) {
                    com.javalens.ui.util.ContextMenus.lastShown().setVisible(false);
                }
            }
            case "scopeMenu" -> frame.searchEverywhereDialog().showScopePicker();
            case "rows" -> System.out.println("DEMO rows " + frame.searchEverywhereDialog().describeRows(arg.isEmpty() ? 25 : Integer.parseInt(arg)));
            case "searchTab" -> {
                String[] p = arg.split("\\|", 2);
                frame.searchEverywhere(p[0], p.length > 1 ? p[1] : "");
            }
            case "editor" -> System.out.println("DEMO editor " + (frame.currentEditor() == null ? "none" : frame.currentEditor().title()
                    + ":" + frame.currentEditor().caretLine()));
            case "openPath" -> frame.openPath(java.nio.file.Path.of(arg));
            case "typeUsages" -> frame.lens().workspace().index().findType(arg).ifPresentOrElse(frame::findUsages,
                    () -> System.out.println("DEMO typeUsages no type " + arg));
            case "entry" -> {
                // entry:<archive name>|<path>
                String[] p = arg.split("\\|", 2);
                frame.lens().workspace().index().archives().stream()
                        .filter(ia -> ia.name().equalsIgnoreCase(p[0]))
                        .map(ia -> ia.archive().find(p[1]))
                        .filter(Optional::isPresent).map(Optional::get).findFirst()
                        .ifPresentOrElse(frame::openEntry, () -> System.out.println("DEMO entry not found " + arg));
            }
            case "link" -> {
                caretAt(arg);
                com.javalens.ui.editor.EditorTab t = frame.currentEditor();
                boolean ok = t != null && t.activeView() != null && t.activeView().openLinkAtCaret();
                System.out.println("DEMO link " + arg + (ok ? " opened" : " is not a link"));
            }
            case "findDump" -> System.out.println("DEMO findTree " + frame.findView().describeTree(arg.isEmpty() ? 30 : Integer.parseInt(arg)));
            case "exit" -> System.exit(0);
            case "close" -> SwingUtilities.invokeLater(() -> frame.dispatchEvent(
                    new java.awt.event.WindowEvent(frame, java.awt.event.WindowEvent.WINDOW_CLOSING)));
            default -> frame.log("Unknown demo step: " + step);
        }
        next(delay);
    }

    /** Puts the caret inside the n-th whole-word occurrence ({@code token#n}, 1-based) in the active text view. */
    private void caretAt(String arg) {
        String[] p = arg.split("#", 2);
        int n = p.length > 1 ? Integer.parseInt(p[1]) : 1;
        com.javalens.ui.editor.EditorTab t = frame.currentEditor();
        com.javalens.ui.editor.SourceView v = t == null ? null : t.activeView();
        if (v == null) {
            System.out.println("DEMO caretAt no editor");
            return;
        }
        String text = v.area().getText();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?<![\\w$])" + java.util.regex.Pattern.quote(p[0]) + "(?![\\w$])")
                .matcher(text);
        for (int i = 0; m.find(); ) {
            if (++i == n) {
                v.area().setCaretPosition(m.start() + 1);
                System.out.println("DEMO caretAt " + arg + " line " + v.caretSourceLine());
                return;
            }
        }
        System.out.println("DEMO caretAt " + arg + " not found");
    }

    /**
     * Right-clicks row n of the list or tree with a context menu inside the view whose class is
     * named {@code View} ({@code View#n}, 0-based), through real mouse events.
     */
    private void viewRclick(String arg) {
        String[] p = arg.split("#", 2);
        javax.swing.JComponent target = null;
        for (java.awt.Window w : java.awt.Window.getWindows()) {
            if (target == null && w.isShowing()) {
                target = findMenuComponent(w, p[0], false);
            }
        }
        int row = 0;
        if (p.length > 1 && p[1].equals("sel")) {
            row = target instanceof javax.swing.JTree t ? t.getLeadSelectionRow()
                    : target instanceof javax.swing.JList<?> l ? l.getSelectedIndex() : 0;
        } else if (p.length > 1) {
            row = Integer.parseInt(p[1]);
        }
        if (target == null) {
            System.out.println("DEMO viewRclick " + p[0] + " no component");
            return;
        }
        java.awt.Rectangle r = null;
        String label = "";
        if (target instanceof javax.swing.JTree t && row >= 0 && row < t.getRowCount()) {
            r = t.getRowBounds(row);
            label = String.valueOf(t.getPathForRow(row).getLastPathComponent());
        } else if (target instanceof javax.swing.JList<?> l && row >= 0 && row < l.getModel().getSize()) {
            r = l.getCellBounds(row, row);
            label = String.valueOf(l.getModel().getElementAt(row));
        }
        if (r == null) {
            System.out.println("DEMO viewRclick " + arg + " no such row");
            return;
        }
        target.scrollRectToVisible(r);
        int x = r.x + Math.min(30, r.width / 2);
        int y = r.y + r.height / 2;
        long now = System.currentTimeMillis();
        target.dispatchEvent(new java.awt.event.MouseEvent(target, java.awt.event.MouseEvent.MOUSE_PRESSED, now,
                java.awt.event.InputEvent.BUTTON3_DOWN_MASK, x, y, 1, false, java.awt.event.MouseEvent.BUTTON3));
        target.dispatchEvent(new java.awt.event.MouseEvent(target, java.awt.event.MouseEvent.MOUSE_RELEASED, now + 50,
                0, x, y, 1, true, java.awt.event.MouseEvent.BUTTON3));
        System.out.println("DEMO viewRclick " + arg + " -> " + (label.length() > 120 ? label.substring(0, 120) : label));
    }

    private static javax.swing.JComponent findMenuComponent(java.awt.Container c, String view, boolean inside) {
        boolean in = inside || c.getClass().getSimpleName().equals(view);
        for (java.awt.Component k : c.getComponents()) {
            if (in && k instanceof javax.swing.JComponent j && j.isShowing()
                    && j.getClientProperty(com.javalens.ui.util.ContextMenus.KEY) != null
                    && (j instanceof javax.swing.JTree || j instanceof javax.swing.JList)) {
                return j;
            }
            if (k instanceof java.awt.Container kc) {
                javax.swing.JComponent f = findMenuComponent(kc, view, in);
                if (f != null) {
                    return f;
                }
            }
        }
        return null;
    }

    private javax.swing.JPopupMenu menuAtCaret() {
        com.javalens.ui.editor.EditorTab t = frame.currentEditor();
        com.javalens.ui.editor.SourceView v = t == null ? null : t.activeView();
        return v == null ? null : frame.editorMenu(v.area(), null);
    }

    private static String describe(javax.swing.JPopupMenu m) {
        if (m == null) {
            return "(none)";
        }
        StringBuilder sb = new StringBuilder();
        for (java.awt.Component c : m.getComponents()) {
            if (c instanceof javax.swing.JMenuItem i) {
                sb.append(i.isEnabled() ? "[x] " : "[ ] ").append(i.getText()).append(" | ");
            }
        }
        return sb.toString();
    }

    /** Clicks the editor-menu item whose label starts with {@code label}. */
    private void menuClick(String label) {
        javax.swing.JPopupMenu m = menuAtCaret();
        if (m != null) {
            for (java.awt.Component c : m.getComponents()) {
                if (c instanceof javax.swing.JMenuItem i && i.getText().startsWith(label)) {
                    System.out.println("DEMO menuClick " + i.getText() + (i.isEnabled() ? "" : " (disabled)"));
                    if (i.isEnabled()) {
                        i.doClick(0);
                    }
                    return;
                }
            }
        }
        System.out.println("DEMO menuClick " + label + " not found");
    }

    private static String clipboard() {
        try {
            Object o = java.awt.Toolkit.getDefaultToolkit().getSystemClipboard().getData(java.awt.datatransfer.DataFlavor.stringFlavor);
            String s = String.valueOf(o);
            return s.length() > 200 ? s.substring(0, 200) + "…" : s;
        } catch (Exception e) {
            return "(" + e.getClass().getSimpleName() + ")";
        }
    }

    private static String plain(String html) {
        return html == null ? "" : html.replaceAll("<[^>]+>", "").replace("&nbsp;", " ").replace("&quot;", "\"").replace("&amp;", "&");
    }

    /** Renders JavaLens' own windows (main frame plus visible popups) into a PNG; never the desktop. */
    private static boolean ownedBy(java.awt.Window w, java.awt.Window owner) {
        for (java.awt.Window o = w.getOwner(); o != null; o = o.getOwner()) {
            if (o == owner) {
                return true;
            }
        }
        return false;
    }

    private void shot(String path) {
        try {
            java.awt.Rectangle fb = frame.getBounds();
            java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(fb.width, fb.height,
                    java.awt.image.BufferedImage.TYPE_INT_RGB);
            java.awt.Graphics2D g = img.createGraphics();
            frame.getRootPane().printAll(g);
            for (java.awt.Window w : java.awt.Window.getWindows()) {
                if (w != frame && w.isShowing() && ownedBy(w, frame)) {
                    java.awt.Point p = w.getLocationOnScreen();
                    java.awt.Point f = frame.getLocationOnScreen();
                    java.awt.Graphics2D g2 = (java.awt.Graphics2D) g.create(p.x - f.x, p.y - f.y, w.getWidth(), w.getHeight());
                    if (w instanceof javax.swing.RootPaneContainer rpc) {
                        rpc.getRootPane().printAll(g2);
                    }
                    g2.dispose();
                }
            }
            g.dispose();
            javax.imageio.ImageIO.write(img, "png", new java.io.File(path));
        } catch (Exception e) {
            frame.log("Screenshot failed: " + e);
        }
    }
}
