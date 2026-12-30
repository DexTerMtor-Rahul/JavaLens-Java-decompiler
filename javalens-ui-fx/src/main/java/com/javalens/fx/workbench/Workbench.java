package com.javalens.fx.workbench;

import com.javalens.core.TaskScheduler;
import com.javalens.fx.components.Chooser;
import com.javalens.fx.components.Dialog;
import com.javalens.fx.components.Overlay;
import com.javalens.fx.components.RowContent;
import com.javalens.fx.components.StatusBar;
import com.javalens.fx.components.Tone;
import com.javalens.ui.common.platform.Command;
import com.javalens.ui.common.platform.Command.Menu;
import com.javalens.ui.common.platform.Commands;
import com.javalens.ui.common.platform.ContextKey;
import com.javalens.ui.common.platform.Dock;
import com.javalens.ui.common.platform.Layout;
import com.javalens.ui.common.platform.Messages;
import com.javalens.ui.common.platform.Services;
import com.javalens.ui.common.platform.Session;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuBar;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.TreeView;
import javafx.scene.input.DragEvent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.BorderPane;
import javafx.stage.Stage;

import java.io.File;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The window without any feature in it. Features are given to the constructor and add what they
 * have through the methods here; after that they reach each other only by running commands.
 */
public final class Workbench {
    private final Services services;
    private final CommandMenus menus;
    private final EditorArea editors;
    private final Navigator navigator;
    private final TabSwitcher switcher;
    private final StatusLine status;
    private final Map<String, Supplier<ViewContent>> views = new LinkedHashMap<>();
    private final Docks docks;
    private final TitleRow titleRow;
    private final Overlay root;
    private final ZenMode zen;
    private Stage stage;
    private MainWindow window;
    private Consumer<List<Path>> onFiles = files -> { };
    private Runnable exit = () -> { };
    private String title = "JavaLens";

    public Workbench(Services services, List<Contribution> features) {
        this.services = services;
        menus = new CommandMenus(services.commands(), services.keys());
        editors = new EditorArea(services);
        editors.setMenus(menus);
        navigator = new Navigator(this);
        switcher = new TabSwitcher(editors);
        status = new StatusLine(services.tasks());
        zen = new ZenMode(services, editors::focus);
        ownCommands();
        features.forEach(f -> f.contribute(this));
        docks = new Docks(services, views, menus, editors, editors::focus);
        titleRow = new TitleRow(services, menus);
        BorderPane frame = new BorderPane(docks, titleRow, null, status.node(), new ActivityBar(services, docks, menus));
        frame.getStyleClass().add("jl-chrome");
        root = new Overlay(frame);
        zen.setContent(frame, root);
        acceptFiles();
        services.commands().setOnBlocked((c, reason) -> services.messages().hint(plain(c) + ": " + lowerStart(reason)));
        services.messages().add(new Messages.Listener() {
            @Override
            public void status(String text) {
                status.message(text);
                if (zen.isOn()) {
                    root.toast(Tone.INFO, text); // the status bar can't be seen
                }
            }

            @Override
            public void toast(Messages.Level level, String text, Messages.Action action) {
                root.toast(tone(level), text, action == null ? null : action.label(), action == null ? null : action.run());
            }
        });
        editors.showSelected();
    }

    private static String plain(Command c) {
        return c.label().replace("…", "");
    }

    private static String lowerStart(String s) {
        return Character.toLowerCase(s.charAt(0)) + s.substring(1);
    }

    /** The colour and icon of a message. */
    public static Tone tone(Messages.Level l) {
        return switch (l) {
            case INFO -> Tone.INFO;
            case SUCCESS -> Tone.SUCCESS;
            case WARNING -> Tone.WARNING;
            case ERROR -> Tone.DANGER;
        };
    }

    private void ownCommands() {
        Commands c = services.commands();
        List<Command> panels = List.of(panels(Dock.LEFT, "Left Panels"), panels(Dock.BOTTOM, "Bottom Panel"), panels(Dock.RIGHT, "Right Panels"),
                Command.of("resetLayout", "Reset Layout", services.layout()::reset));
        panels.forEach(c::add);
        c.add(Command.of("closeTab", "Close Tab", editors::closeCurrent).icon("close").in(Menu.FILE, 30, 2).needs(ContextKey.TAB_OPEN),
                Command.of("closeAll", "Close All Tabs", editors::closeAll).in(Menu.FILE, 30, 3).needs(ContextKey.TAB_OPEN),
                Command.of("reopenClosedTab", "Reopen Closed Tab", editors::reopenClosed).in(Menu.FILE, 30, 4).needs(ContextKey.CLOSED_TAB),
                Command.of("copy", "Copy", () -> send(KeyCode.C)).icon("copy").shownKey("Ctrl+C").in(Menu.EDIT, 0, 1).blockedWhen(this::nothingToCopy),
                Command.of("selectAll", "Select All", () -> send(KeyCode.A)).shownKey("Ctrl+A").in(Menu.EDIT, 0, 4).blockedWhen(this::nothingToCopy),
                Command.of("exit", "Exit", () -> exit.run()).in(Menu.FILE, 90, 1),
                Command.of("hideView", "Hide Active Panel", () -> docks().hideFocused()).icon("hide").in(Menu.VIEW, 1, 1).needs(ContextKey.VIEW_FOCUSED),
                Command.of(ZenMode.COMMAND, "Zen Mode", zen::toggle).icon("expand").checked(zen::isOn).in(Menu.VIEW, 1, 2),
                Command.menu("panels", "Panels", () -> panels).in(Menu.VIEW, 1, 3),
                Command.of("splitRight", "Split Right", editors::splitRight).icon("split").in(Menu.VIEW, 30, 1).needs(ContextKey.TAB_OPEN),
                Command.of("back", "Back", editors::back).icon("back").in(Menu.NAVIGATE, 0, 1).needs(ContextKey.CAN_GO_BACK),
                Command.of("forward", "Forward", editors::forward).icon("forward").in(Menu.NAVIGATE, 0, 2).needs(ContextKey.CAN_GO_FORWARD),
                Command.of("recent", "Recent Files…", this::recentFiles).icon("history").in(Menu.NAVIGATE, 0, 3)
                        .blockedWhen(() -> editors.recent().isEmpty() ? "No file was opened yet" : null),
                Command.of("nextTab", "Next Tab", () -> switcher.step(true)).in(Menu.NAVIGATE, 0, 4).needs(ContextKey.TWO_TABS),
                Command.of("previousTab", "Previous Tab", () -> switcher.step(false)).in(Menu.NAVIGATE, 0, 5).needs(ContextKey.TWO_TABS));
    }

    private Command panels(Dock d, String label) {
        return Command.of(TitleRow.command(d), label, () -> docks().toggle(d)).icon(TitleRow.icon(d)).checked(() -> !services.layout().openIn(d).isEmpty())
                .blockedWhen(() -> services.layout().in(d).isEmpty() ? "No panel is at this side" : null);
    }

    /** What had the keyboard last, not counting the menu bar: that is what Copy in the Edit menu means. */
    private Node lastFocus;
    /** What {@link #run(String, Subject)} is about, while it runs. */
    private Subject given;

    private void focused(Node n) {
        for (Node p = n; p != null; p = p.getParent()) {
            if (p instanceof MenuBar) {
                return;
            }
        }
        lastFocus = n;
    }

    private String nothingToCopy() {
        return lastFocus instanceof TextInputControl || lastFocus instanceof ListView<?> || lastFocus instanceof TreeView<?>
                || lastFocus != null && lastFocus.getAccessibleRole() == AccessibleRole.TEXT_AREA ? null : "Click into a text or a list first";
    }

    /** Lists, texts and code know these keys themselves. */
    private void send(KeyCode key) {
        lastFocus.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", key, false, true, false, false));
    }

    /** The one before the current file is selected, so the key and Enter go back and forth between two files. */
    private void recentFiles() {
        List<EditorArea.Recent> files = editors.recent();
        Chooser<EditorArea.Recent> box = new Chooser<>("Recent files", "Recent files", text -> files.stream()
                .filter(f -> (f.name() + " " + f.where()).toLowerCase(Locale.ROOT).contains(text.strip().toLowerCase(Locale.ROOT))).toList(),
                f -> RowContent.of(f.glyph(), f.name()).detail(f.where()).tip(f.tip()), "No recent file has this name",
                f -> editors.open(f.input()), f -> editors.open(f.input(), null, EditorArea.How.BESIDE));
        if (editors.current() != null && files.size() > 1) {
            box.startAt(files.get(1));
        }
        box.show(stage);
    }

    private Docks docks() {
        return docks;
    }

    // ------------------------------------------------------------------ for the features

    public Services services() {
        return services;
    }

    public CommandMenus menus() {
        return menus;
    }

    public EditorArea editors() {
        return editors;
    }

    /** Goes to classes, members and lines, wherever they are. */
    public Navigator navigator() {
        return navigator;
    }

    /** What the user is on. While the menu bar is open, that is what they were on before. */
    public Subject subject() {
        if (given != null) {
            return given;
        }
        Subject s = docks.subject(lastFocus);
        return s != Subject.NONE || editors.current() == null ? s : editors.current().subject();
    }

    /** Runs a command on something else than what the user is on, for example on a line that was clicked. */
    public void run(String command, Subject about) {
        given = about;
        try {
            services.commands().run(command);
        } finally {
            given = null;
        }
    }

    /** Adds a panel and the command in the View menu that goes to it. {@code content} is made when it is first shown. */
    public void addView(Layout.View v, Supplier<ViewContent> content) {
        services.layout().add(v);
        views.put(v.id(), content);
        services.commands().add(Command.of(v.id(), v.title(), () -> docks.toggle(v.id())).icon(v.icon()).in(Menu.VIEW, 0, views.size()));
    }

    /** Opens a panel and puts the keyboard into it. */
    public void showView(String id) {
        docks.show(id);
    }

    public void addEditor(EditorProvider p) {
        editors.addProvider(p);
    }

    /** Opens the files that were open when JavaLens was closed. Their archives must be open. */
    public void reopenFiles() {
        List<Session.Tab> tabs = services.session().last().tabs;
        services.later(TaskScheduler.Priority.NAVIGATE, () -> editors.find(tabs), editors::restore,
                error -> services.messages().error("Can't reopen the files of the last session: " + Messages.reason(error), error));
    }

    /** What is in the middle of the window while no file is open. */
    public void setStartPage(Supplier<Node> page) {
        editors.setStartPage(page);
    }

    public void addStatus(StatusBar.Segment s) {
        status.add(s);
    }

    /** @param open what is open, or null: it stands in the search box, and with the name of the application in the task bar */
    public void setPlace(String open) {
        title = open == null ? "JavaLens" : open + " – JavaLens";
        titleRow.setPlace(open);
        if (stage != null) {
            stage.setTitle(title);
        }
    }

    public String title() {
        return title;
    }

    /** Asks something that has to be answered first. */
    public void ask(Dialog d) {
        root.show(d);
    }

    /** For the file dialogs of Windows; null in tests without a window. */
    public Stage stage() {
        return stage;
    }

    // ------------------------------------------------------------------ files from outside

    /** Who opens files that were dropped on the window or came with the start of JavaLens. */
    public void setOnFiles(Consumer<List<Path>> c) {
        onFiles = c;
    }

    public void openFiles(List<Path> files) {
        if (!files.isEmpty()) {
            onFiles.accept(files);
        }
    }

    /** Files from a second start of JavaLens: the window comes to the front, also when there are none. */
    public void openFromOutside(List<Path> files) {
        openFiles(files);
        if (window != null) {
            window.toFront();
        }
    }

    private void acceptFiles() {
        root.addEventHandler(DragEvent.DRAG_OVER, e -> {
            if (e.getDragboard().hasFiles() && !root.isAsking()) {
                e.acceptTransferModes(TransferMode.COPY);
                e.consume();
            }
        });
        root.addEventHandler(DragEvent.DRAG_DROPPED, e -> {
            if (e.getDragboard().hasFiles()) {
                openFiles(e.getDragboard().getFiles().stream().map(File::toPath).toList());
                e.setDropCompleted(true);
                e.consume();
            }
        });
    }

    // ------------------------------------------------------------------ the window

    /** @param onExit ends the application after everything was remembered */
    public void show(Stage s, Runnable onExit) {
        stage = s;
        zen.setStage(s);
        window = new MainWindow(s, services.session());
        exit = () -> {
            remember();
            onExit.run();
        };
        Scene scene = new Scene(root);
        new Keys(services.keys(), services.commands(), root::isAsking).install(scene);
        s.setScene(scene);
        s.setOnCloseRequest(e -> {
            e.consume();
            exit.run();
        });
        s.setTitle(title);
        scene.focusOwnerProperty().addListener((o, was, now) -> focused(now));
        titleRow.attach(s);
        window.open();
        editors.focus();
    }

    private void remember() {
        services.session().setLayout(zen.layout());
        if (!services.lens().workspace().roots().isEmpty() || !editors.editors().isEmpty()) {
            editors.remember(services.session()); // otherwise the files of last time can still be reopened
        }
        window.remember();
        services.session().end();
        services.lens().saveSettings();
    }

    /** The content of the window, for tests and pictures. */
    public Overlay root() {
        return root;
    }
}
