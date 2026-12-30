package com.javalens.fx.dev;

import com.javalens.fx.components.FileDialogs;
import com.javalens.fx.components.code.CodeView;
import com.javalens.fx.workbench.Editor;
import com.javalens.fx.workbench.Workbench;
import com.javalens.ui.common.platform.Shortcut;
import javafx.animation.PauseTransition;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.IndexedCell;
import javafx.scene.control.Labeled;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuBar;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.PickResult;
import javafx.stage.Window;
import javafx.util.Duration;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;

/**
 * Drives the real application for checks and pictures: {@code -Djavalens.demo=step;step} or
 * {@code -Djavalens.demo=@file} with a step per line. It knows names on the screen and commands,
 * no feature. Pictures show only our own window.
 *
 * <pre>
 *   wait:500           waitIndex              open:D:/some.ear       size:1280x800
 *   command:open       press:Ctrl+Alt+Left    type:text              shiftShift
 *   click:Collapse All dclick:web.xml         rclick:web.xml         menu:File        menu:Copy
 *   closeMenus         shot:D:/picture.png    print:tree             exit
 *   answer:D:/out.zip  (what the next file dialog answers without being shown)
 * </pre>
 */
public final class DemoScript {
    private static final int BETWEEN_MS = 250;
    private static final int INDEX_CHECK_MS = 200;
    private static final int MOST_WAITS = 3000;

    private final Workbench workbench;
    private final Deque<String> steps = new ArrayDeque<>();
    private long since = System.nanoTime();
    private int waited;

    private DemoScript(Workbench w, List<String> steps) {
        workbench = w;
        this.steps.addAll(steps);
        // Another program in front closes menus and popups, so what comes next can fail.
        w.stage().focusedProperty().addListener((o, was, now) -> System.out.println("DEMO the window " + (now ? "has" : "lost") + " the keyboard"));
    }

    public static void install(Workbench w) {
        String demo = System.getProperty("javalens.demo");
        if (demo == null) {
            return;
        }
        try {
            List<String> steps = demo.startsWith("@") ? Files.readAllLines(Path.of(demo.substring(1))) : Arrays.asList(demo.split(";"));
            new DemoScript(w, steps.stream().map(String::strip).filter(s -> !s.isEmpty() && !s.startsWith("#")).toList()).next(BETWEEN_MS);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private void next(int ms) {
        PauseTransition p = new PauseTransition(Duration.millis(ms));
        p.setOnFinished(e -> run());
        p.play();
    }

    private void run() {
        String step = steps.poll();
        if (step == null) {
            return;
        }
        int colon = step.indexOf(':');
        String what = colon < 0 ? step : step.substring(0, colon);
        String arg = colon < 0 ? "" : step.substring(colon + 1);
        int pause = BETWEEN_MS;
        try {
            switch (what) {
                case "wait" -> pause = Integer.parseInt(arg);
                case "waitIndex" -> {
                    if (workbench.services().lens().workspace().roots().isEmpty() || workbench.services().lens().workspace().isIndexing()) {
                        steps.addFirst(step);
                        pause = INDEX_CHECK_MS;
                    }
                }
                case "open" -> workbench.openFiles(List.of(Path.of(arg)));
                case "size" -> size(arg);
                case "command" -> workbench.services().commands().run(arg);
                case "press" -> press(arg);
                case "type" -> type(arg);
                case "shiftShift" -> {
                    key(KeyCode.SHIFT, new Shortcut(16, false, false, true));
                    key(KeyCode.SHIFT, new Shortcut(16, false, false, true));
                }
                case "click" -> click(arg, 1);
                case "dclick" -> click(arg, 2);
                case "rclick" -> contextMenu(arg);
                case "menu" -> menu(arg);
                case "closeMenus" -> closeMenus();
                case "shot" -> Shots.save(workbench.stage(), Path.of(arg));
                case "print" -> print(arg);
                case "time" -> {
                    System.out.println("   " + arg + ": " + (System.nanoTime() - since) / 1_000_000 + " ms");
                    since = System.nanoTime();
                }
                case "waitMatches" -> {
                    if (!(find("Filter the project tree").getScene().lookup(".jl-count") instanceof Labeled l) || l.getText().isEmpty()) {
                        steps.addFirst(step);
                        pause = 10;
                    }
                }
                case "waitText" -> {
                    if (!isTextShown(workbench.editors().current())) {
                        if (++waited > MOST_WAITS) {
                            waited = 0;
                            throw new IllegalStateException("No text came");
                        }
                        steps.addFirst(step);
                        next(10);
                        return;
                    }
                    waited = 0;
                }
                case "answer" -> FileDialogs.answerNext(new File(arg));
                case "exit" -> workbench.services().commands().run("exit");
                default -> throw new IllegalArgumentException("Unknown step");
            }
            System.out.println("DEMO " + step);
        } catch (Exception e) {
            System.out.println("DEMO FAILED " + step + ": " + e);
        }
        next(pause);
    }

    private void size(String arg) {
        int x = arg.indexOf('x');
        workbench.stage().setMaximized(false);
        workbench.stage().setWidth(Integer.parseInt(arg.substring(0, x)));
        workbench.stage().setHeight(Integer.parseInt(arg.substring(x + 1)));
    }

    // ------------------------------------------------------------------ finding things

    /** Everything on the screen, popups first. */
    private List<Node> nodes() {
        List<Node> all = new ArrayList<>();
        List<Window> windows = new ArrayList<>(Window.getWindows());
        windows.sort((a, b) -> Boolean.compare(a == workbench.stage(), b == workbench.stage()));
        windows.stream().filter(w -> w.isShowing() && w.getScene() != null).forEach(w -> collect(w.getScene().getRoot(), all));
        return all;
    }

    private static void collect(Node n, List<Node> to) {
        if (n.isVisible()) {
            to.add(n);
            if (n instanceof Parent p) {
                p.getChildrenUnmodifiable().forEach(c -> collect(c, to));
            }
        }
    }

    private Node find(String name) {
        return nodes().stream().filter(n -> name.equals(n.getAccessibleText()) || n instanceof Labeled l && name.equals(l.getText())
                || n instanceof IndexedCell<?> && n.getAccessibleText() != null && n.getAccessibleText().startsWith(name + "  "))
                .findFirst().orElseThrow(() -> new IllegalArgumentException("Nothing is called " + name));
    }

    // ------------------------------------------------------------------ input

    private void click(String name, int times) {
        Node n = find(name);
        if (n instanceof ButtonBase b && times == 1) {
            b.requestFocus();
            b.fire();
            return;
        }
        for (int i = 1; i <= times; i++) {
            for (var type : List.of(MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_CLICKED)) {
                var p = n.localToScene(n.getLayoutBounds().getCenterX(), n.getLayoutBounds().getCenterY());
                var s = n.localToScreen(n.getLayoutBounds().getCenterX(), n.getLayoutBounds().getCenterY());
                boolean down = type == MouseEvent.MOUSE_PRESSED;
                Event.fireEvent(n, new MouseEvent(type, p.getX(), p.getY(), s.getX(), s.getY(), MouseButton.PRIMARY, i, false, false,
                        false, false, down, false, false, false, false, true, new PickResult(n, p.getX(), p.getY())));
            }
        }
    }

    private boolean isTextShown(Editor e) {
        for (Node n : nodes()) {
            if (n instanceof CodeView v && !v.document().text().isEmpty()) {
                for (Node p = v; p != null && e != null; p = p.getParent()) {
                    if (p == e.node()) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** @param name empty for the menu key, which opens the menu of the control with the keyboard */
    private void contextMenu(String name) {
        if (name.isEmpty()) {
            Node n = target();
            var s = n.localToScreen(n.getLayoutBounds().getWidth() / 3, n.getLayoutBounds().getHeight() / 4);
            Event.fireEvent(n, new ContextMenuEvent(ContextMenuEvent.CONTEXT_MENU_REQUESTED, 0, 0, s.getX(), s.getY(), true, null));
            return;
        }
        click(name, 1);
        Node n = find(name);
        var s = n.localToScreen(n.getLayoutBounds().getWidth() / 3, n.getLayoutBounds().getHeight());
        Event.fireEvent(n, new ContextMenuEvent(ContextMenuEvent.CONTEXT_MENU_REQUESTED, 0, 0, s.getX(), s.getY(), false, null));
    }

    /** Opens a menu of the menu bar, or a sub menu of the one that is open. */
    private void menu(String name) {
        for (Node n : nodes()) {
            if (n instanceof MenuBar bar) {
                for (Menu m : bar.getMenus()) {
                    if (m.getText().replace("_", "").equals(name)) {
                        m.show();
                        return;
                    }
                    for (var i : m.getItems()) {
                        if (m.isShowing() && i instanceof Menu sub && sub.getText().equals(name)) {
                            sub.show();
                            return;
                        }
                    }
                }
            }
        }
        throw new IllegalArgumentException("No menu is called " + name);
    }

    private void closeMenus() {
        // Hiding a menu from outside would leave its title lit; Esc is what the user does.
        Node at = workbench.stage().getScene().getFocusOwner();
        Event.fireEvent(at == null ? workbench.root() : at, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ESCAPE, false, false, false, false));
        List.copyOf(Window.getWindows()).stream().filter(w -> w != workbench.stage()).forEach(Window::hide);
    }

    private void press(String shortcut) {
        Shortcut s = Shortcut.parse(shortcut);
        key(Arrays.stream(KeyCode.values()).filter(k -> k.getCode() == s.key()).findFirst().orElseThrow(), s);
    }

    private void key(KeyCode code, Shortcut s) {
        for (var type : List.of(KeyEvent.KEY_PRESSED, KeyEvent.KEY_RELEASED)) {
            Event.fireEvent(target(), new KeyEvent(type, "", "", code, s.shift(), s.ctrl(), s.alt(), false));
        }
    }

    private void type(String text) {
        for (char c : text.toCharArray()) {
            Event.fireEvent(target(), new KeyEvent(KeyEvent.KEY_TYPED, String.valueOf(c), "", KeyCode.UNDEFINED, false, false, false, false));
        }
    }

    /** Where the keyboard is: in a popup if there is one with a control in it. */
    private Node target() {
        for (Window w : Window.getWindows()) {
            if (w != workbench.stage() && w.isShowing() && w.getScene() != null && w.getScene().getFocusOwner() != null) {
                return w.getScene().getFocusOwner();
            }
        }
        Node owner = workbench.stage().getScene().getFocusOwner();
        return owner == null ? workbench.root() : owner;
    }

    // ------------------------------------------------------------------ what can be checked in the output

    private void print(String what) {
        switch (what) {
            case "rows" -> nodes().stream().filter(n -> n instanceof IndexedCell<?> c && !c.isEmpty()).forEach(n ->
                    System.out.println("   " + (((IndexedCell<?>) n).isSelected() ? "> " : "  ") + n.getAccessibleText()));
            case "focus" -> System.out.println("   focus: " + target());
            case "title" -> System.out.println("   title: " + workbench.title());
            case "tabs" -> workbench.editors().inputs().forEach(i -> System.out.println("   tab: " + i));
            case "memory" -> {
                System.gc();
                Runtime r = Runtime.getRuntime();
                System.out.println("   heap: " + (r.totalMemory() - r.freeMemory()) / 1_000_000 + " MB");
            }
            default -> throw new IllegalArgumentException("Can't print " + what);
        }
    }
}
