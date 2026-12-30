package com.javalens.fx;

import com.javalens.api.vfs.Archive;
import com.javalens.api.vfs.Entry;
import com.javalens.api.vfs.EntryKind;
import com.javalens.core.JavaLens;
import com.javalens.core.JavaLensHome;
import com.javalens.core.WorkspaceListener;
import com.javalens.fx.components.code.CodeView;
import com.javalens.fx.workbench.ClassEditor;
import com.javalens.fx.workbench.Editor;
import com.javalens.fx.workbench.Workbench;
import com.javalens.index.WorkspaceIndex;
import com.javalens.ui.common.platform.Messages;
import com.javalens.ui.common.platform.Services;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Labeled;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextField;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.PickResult;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** The whole application with a home of its own, drawn into memory. For use inside {@link Fx#run}. */
final class App implements AutoCloseable {
    final JavaLens lens;
    final Services services;
    final Workbench workbench;
    final Stage stage = new Stage();
    boolean ended;
    private int opened;
    private int indexed;

    App(Path home) {
        lens = new JavaLens(new JavaLensHome(home), true);
        lens.settings().decompileBudgetMillis = 60_000; // or a busy computer decides which engine a test sees
        lens.applySettings();
        services = Services.of(lens, Platform::runLater);
        services.messages().add(new Messages.Listener() {
            @Override
            public void status(String text) {
                opened += text.endsWith(" opened") ? 1 : 0;
            }
        });
        lens.workspace().addListener(new WorkspaceListener() {
            @Override
            public void indexChanged(WorkspaceIndex index, boolean complete) {
                Platform.runLater(() -> indexed += complete ? 1 : 0);
            }
        });
        workbench = new Workbench(services, JavaLensFx.features());
        workbench.show(stage, () -> ended = true);
        layout();
    }

    /** Opens files as if they were dropped on the window, and waits until they are indexed. */
    App open(Path... files) {
        workbench.openFiles(List.of(files));
        return opened(files.length);
    }

    /** Waits for archives whose opening has begun. */
    App opened(int count) {
        Fx.await("the archives are open", () -> opened >= count);
        opened -= count;
        indexed();
        return this;
    }

    void indexed() {
        Fx.await("indexing ends", () -> indexed > 0 && !lens.workspace().isIndexing() && services.tasks().running().isEmpty());
        indexed = 0;
        layout();
    }

    void run(String command) {
        services.commands().run(command);
        layout();
    }

    void layout() {
        Fx.layout(workbench.root());
    }

    /** A class or file of the open archives. */
    Entry entry(String path) {
        for (Archive root : lens.workspace().roots()) {
            Entry e = entry(root, path);
            if (e != null) {
                return e;
            }
        }
        throw new AssertionError("No file is called " + path);
    }

    private static Entry entry(Archive a, String path) {
        for (Entry e : a.allEntries()) {
            if (e.path().endsWith(path)) {
                return e;
            }
        }
        for (Entry n : a.allEntries()) {
            if (n.kind() == EntryKind.ARCHIVE) {
                try {
                    Entry e = entry(a.openNested(n), path);
                    if (e != null) {
                        return e;
                    }
                } catch (IOException e) {
                    throw new AssertionError(e);
                }
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ what is on the screen

    /** Everything visible in the window and its popups. */
    static List<Node> visible() {
        List<Node> all = new ArrayList<>();
        for (Window w : Window.getWindows()) {
            if (w.isShowing() && w.getScene() != null) {
                collect(w.getScene().getRoot(), all);
            }
        }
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

    /** The control with this name for screen readers, or with this text. */
    static Node find(String name) {
        return visible().stream().filter(n -> name.equals(nameOf(n))).findFirst().orElseThrow(() -> new AssertionError("Nothing is called " + name));
    }

    static boolean has(String name) {
        return visible().stream().anyMatch(n -> name.equals(nameOf(n)));
    }

    /** Some visible text contains this. */
    static boolean says(String text) {
        return visible().stream().anyMatch(n -> n instanceof Labeled l && l.getText() != null && l.getText().contains(text));
    }

    /** The answer to a key or click, which comes a moment later. */
    static void awaitText(String text) {
        Fx.await("it says " + text, () -> says(text));
    }

    /** The box with this name; the title over it can have the same. */
    static TextField field(String name) {
        return visible().stream().filter(n -> n instanceof TextField && name.equals(n.getAccessibleText())).map(TextField.class::cast).findFirst()
                .orElseThrow(() -> new AssertionError("No box is called " + name));
    }

    static String nameOf(Node n) {
        return n.getAccessibleText() != null ? n.getAccessibleText() : n instanceof Labeled l ? l.getText() : null;
    }

    // ------------------------------------------------------------------ editors

    /** Opens a file in a tab that stays and waits until it is there with everything known about it. */
    CodeView code(String path) {
        workbench.editors().open(entry(path));
        return code();
    }

    /** The text in front, once it is there. */
    CodeView code() {
        Node[] found = {null};
        Fx.await("the text is there", () -> {
            found[0] = in(workbench.editors().current(), CodeView.class);
            return found[0] != null && !((CodeView) found[0]).document().text().isEmpty();
        });
        layout();
        return (CodeView) found[0];
    }

    /** Something of a kind that can be seen in an editor, or null. */
    static <T extends Node> T in(Editor e, Class<T> kind) {
        List<Node> all = new ArrayList<>();
        if (e != null) {
            collect(e.node(), all);
        }
        return all.stream().filter(kind::isInstance).map(kind::cast).findFirst().orElse(null);
    }

    /** Waits until the members of the class in front are known. */
    void members() {
        Fx.await("the members are known", () -> workbench.editors().current() instanceof ClassEditor c && !c.members().lines().isEmpty());
        layout();
    }

    /** Puts the caret at the start of a part of the text, as a click does. */
    static void caret(CodeView v, String part) {
        int at = v.document().text().indexOf(part);
        if (at < 0) {
            throw new AssertionError("The text has no " + part);
        }
        v.goTo(v.document().lines().lineOf(at), at - v.document().lines().start(v.document().lines().lineOf(at)), false);
    }

    static Node focus() {
        return Window.getWindows().stream().filter(w -> w.isShowing() && w.isFocused()).findFirst()
                .orElseGet(() -> Window.getWindows().get(Window.getWindows().size() - 1)).getScene().getFocusOwner();
    }

    // ------------------------------------------------------------------ menus

    /** Chooses an item, as a click does. */
    static void pick(MenuItem i) {
        if (i instanceof CheckMenuItem c) {
            c.setSelected(!c.isSelected()); // the menu itself does this
        }
        i.fire();
    }

    /** The menu over something, as after a right-click on it. */
    static List<MenuItem> contextMenu(Node n) {
        var s = n.localToScene(n.getLayoutBounds());
        var b = n.localToScreen(n.getLayoutBounds());
        // As from the keyboard for what has it, because that is asked for on the node itself.
        Event.fireEvent(n, new ContextMenuEvent(ContextMenuEvent.CONTEXT_MENU_REQUESTED, s.getMinX() + 5, s.getMinY() + 5, b.getMinX() + 5, b.getMinY() + 5,
                n.isFocused(), new PickResult(n, s.getMinX() + 5, s.getMinY() + 5)));
        ContextMenu m = Window.getWindows().stream().filter(ContextMenu.class::isInstance).map(ContextMenu.class::cast).findFirst()
                .orElseThrow(() -> new AssertionError("No menu opened"));
        List<MenuItem> items = List.copyOf(m.getItems());
        m.hide();
        return items;
    }

    List<Menu> menus() {
        return visible().stream().filter(MenuBar.class::isInstance).map(MenuBar.class::cast).findFirst().orElseThrow().getMenus();
    }

    /** The menu behind a button, filled as when the user opens it. */
    static List<MenuItem> menuOf(String button) {
        MenuButton b = (MenuButton) find(button);
        b.show();
        List<MenuItem> items = List.copyOf(b.getItems());
        b.hide();
        return items;
    }

    static MenuItem item(List<? extends MenuItem> items, String text) {
        return items.stream().filter(i -> text.equals(i.getText())).findFirst()
                .orElseThrow(() -> new AssertionError("No item is called " + text + " in " + items.stream().map(MenuItem::getText).toList()));
    }

    @Override
    public void close() {
        stage.hide();
        services.session().end(); // nothing may be written once the test is over
        lens.close();
    }
}
