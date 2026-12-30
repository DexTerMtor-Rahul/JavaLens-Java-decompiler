package com.javalens.fx.features.editor;

import com.javalens.api.decompile.DecompilerEngine;
import com.javalens.api.vfs.Archive;
import com.javalens.api.vfs.Entry;
import com.javalens.api.vfs.EntryKind;
import com.javalens.core.TaskScheduler.Priority;
import com.javalens.core.WorkspaceListener;
import com.javalens.fx.components.Menus;
import com.javalens.fx.components.StatusBar;
import com.javalens.fx.components.Texts;
import com.javalens.fx.workbench.Contribution;
import com.javalens.fx.workbench.Editor;
import com.javalens.fx.workbench.EditorArea;
import com.javalens.fx.workbench.EditorArea.How;
import com.javalens.fx.workbench.EditorProvider;
import com.javalens.fx.workbench.Workbench;
import com.javalens.index.Sym;
import com.javalens.index.WorkspaceIndex;
import com.javalens.ui.common.editor.EntryKey;
import com.javalens.ui.common.editor.Symbols;
import com.javalens.ui.common.platform.Command;
import com.javalens.ui.common.platform.Command.Menu;
import com.javalens.ui.common.platform.Commands;
import com.javalens.ui.common.platform.ContextKey;
import javafx.scene.control.MenuItem;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Stream;

/** Shows classes, source files, texts, pictures and bytes, with the commands that work on them. */
public final class EditorContribution implements Contribution {
    private static final String READING = "The file is still being read";
    private static final String NO_JAVA = "Open a class or a Java source file first";

    private Kit kit;
    private StatusBar.Segment caret;
    private StatusBar.Segment release;
    private StatusBar.Segment engine;
    private Set<Archive> open = Set.of();

    @Override
    public void contribute(Workbench w) {
        kit = new Kit(w);
        w.addEditor(new EditorProvider() {
            @Override
            public Object accept(Object input) {
                return input instanceof Entry e && !e.isDirectory() ? kit.lens.sources().outerEntry(e) : null;
            }

            @Override
            public Editor open(Object accepted) {
                Entry e = (Entry) accepted;
                return e.kind() == EntryKind.CLASS ? new ClassFileEditor(kit, e)
                        : e.name().endsWith(".java") ? new SourceFileEditor(kit, e) : new ResourceEditor(kit, e);
            }

            @Override
            public String key(Object accepted) {
                return EntryKey.of((Entry) accepted);
            }

            @Override
            public Object find(String key) throws IOException {
                Entry e = EntryKey.find(kit.lens.workspace().roots(), key);
                if (e != null) {
                    return e;
                }
                // Not one of the open archives: maybe a loose file from last time, still on disk.
                Path location = Path.of(EntryKey.location(key));
                if (!Files.exists(location)) {
                    return null;
                }
                Archive loose = kit.lens.workspace().openLoose(location);
                return loose == null ? null : EntryKey.find(List.of(loose), key);
            }
        });
        w.editors().setTabMenu(i -> EditorArea.fileOf(i) == null ? List.of()
                : List.of(Menus.item("copy", "Copy Path", null, () -> kit.copy(EntryKey.of(EditorArea.fileOf(i)))),
                        Menus.item("project", "Select in Project", kit.menus().key("selectInProject"), () -> {
                            w.editors().open(i); // the tab may be behind another one
                            w.services().commands().run("selectInProject");
                        })));
        status(w);
        commands();
        follow(w);
    }

    // ------------------------------------------------------------------ what is in front

    private FileEditor editor() {
        return kit.editors().current() instanceof FileEditor f ? f : null;
    }

    /** The view in front, or null. */
    private Pane pane() {
        return editor() == null ? null : editor().pane();
    }

    private TextPane text() {
        return pane() instanceof TextPane t ? t : null;
    }

    private ClassFileEditor classFile() {
        return editor() instanceof ClassFileEditor c ? c : null;
    }

    private Stream<FileEditor> all() {
        return kit.editors().editors().stream().filter(FileEditor.class::isInstance).map(FileEditor.class::cast);
    }

    // ------------------------------------------------------------------ keeping up with the rest

    private void follow(Workbench w) {
        w.editors().onChange(this::showWhere);
        w.editors().onCaret(this::showWhere);
        kit.services.bookmarks().addListener(() -> kit.services.ui().execute(() ->
                all().flatMap(e -> e.panes().stream()).forEach(p -> {
                    if (p instanceof TextPane t) {
                        t.refreshBookmarks();
                    }
                })));
        kit.lens.workspace().addListener(new WorkspaceListener() {
            @Override
            public void archivesChanged() {
                kit.services.ui().execute(EditorContribution.this::closeGone);
            }

            @Override
            public void indexChanged(WorkspaceIndex index, boolean complete) {
                kit.services.ui().execute(() -> indexGrew(complete));
            }
        });
    }

    /** Closes the files of closed archives. Downloaded sources are in no open archive and stay. */
    private void closeGone() {
        Set<Archive> now = new HashSet<>(kit.lens.workspace().roots());
        if (kit.lens.workspace().jdk() != null) {
            now.add(kit.lens.workspace().jdk());
        }
        Set<Archive> gone = new HashSet<>(open);
        gone.removeAll(now);
        open = now;
        if (!gone.isEmpty()) {
            kit.editors().closeGone(i -> EditorArea.fileOf(i) != null && gone.contains(EditorArea.fileOf(i).archive().outermost()));
        }
    }

    /** What a name leads to depends on the index. While it grows, only the file in front keeps up. */
    private void indexGrew(boolean complete) {
        (complete ? all() : Stream.ofNullable(editor())).forEach(e -> {
            for (Pane p : e.panes()) {
                if (p instanceof JavaPane j) {
                    j.findMembers();
                } else if (p instanceof LinkedPane l && l.isReady()) {
                    l.findLinks();
                }
            }
            if (complete && e instanceof SourceFileEditor s) {
                s.findClass();
            }
        });
    }

    // ------------------------------------------------------------------ status bar

    private void status(Workbench w) {
        caret = StatusBar.Segment.action("", "Where the caret is. Click to go to a line", () -> kit.services.commands().run("gotoLine"));
        release = StatusBar.Segment.text("", "Java version the class was compiled for");
        engine = StatusBar.Segment.menu(engineName(kit.lens.settings().engine), "Decompiler for new tabs", this::engines);
        kit.services.preferences().follow(s -> s.engine, id -> engine.setText(engineName(id)));
        w.addStatus(caret);
        w.addStatus(release);
        w.addStatus(engine);
        showStatus();
    }

    /** A jump within a file counts as a change and not as a move of the caret, so both come here. */
    private void showWhere() {
        showStatus();
        if (editor() != null) {
            editor().showPath();
        }
    }

    private void showStatus() {
        Pane p = pane();
        caret.setText(p == null || !p.isReady() ? null : p.position());
        release.setText(classFile() == null ? null : classFile().release());
    }

    private String engineName(String id) {
        return kit.lens.engines().byId(id).map(DecompilerEngine::displayName).orElse(id);
    }

    private List<MenuItem> engines() {
        return kit.lens.engines().javaEngines().stream()
                .map(e -> (MenuItem) Menus.choice(e.displayName() + "  " + e.version(), e.id().equals(kit.lens.settings().engine), () -> {
                    kit.services.preferences().change(s -> s.engine = e.id());
                    kit.services.messages().status("New tabs are decompiled with " + e.displayName());
                })).toList();
    }

    // ------------------------------------------------------------------ commands

    private void commands() {
        Commands c = kit.services.commands();
        c.add(Command.of("copyReference", "Copy Reference", () -> copyName(true)).in(Menu.EDIT, 0, 2).needs(ContextKey.FILE_OPEN),
                Command.of("copyQualifiedName", "Copy Qualified Name", () -> copyName(false)).in(Menu.EDIT, 0, 3).needs(ContextKey.FILE_OPEN),

                searching("find", "Find in Editor…", Pane::find).icon("search").in(Menu.EDIT, 10, 1),
                searching("findNext", "Find Next", p -> p.findNext(true)).in(Menu.EDIT, 10, 2),
                searching("findPrev", "Find Previous", p -> p.findNext(false)).in(Menu.EDIT, 10, 3),
                Command.of("bookmark", "Toggle Bookmark", () -> text().toggleBookmark(text().code.caretLine())).icon("bookmark").in(Menu.EDIT, 20, 1)
                        .needs(ContextKey.FILE_OPEN).blockedWhen(this::noBookmark),

                view("showPreview", "Preview").in(Menu.VIEW, 10, 0),
                view("showSource", "Source").in(Menu.VIEW, 10, 1),
                view("showBytecode", "Bytecode").in(Menu.VIEW, 10, 2),
                view("showHex", "Hex").in(Menu.VIEW, 10, 3),
                Command.of("toggleBytecode", "Source or Bytecode", () -> classFile().switchTo(classFile().view() == View.SOURCE ? View.BYTECODE : View.SOURCE))
                        .icon("bytecode").in(Menu.VIEW, 10, 4).needs(ContextKey.CLASS_OPEN),
                Command.of("toggleSource", "Original or Decompiled Source", this::toggleSource).in(Menu.VIEW, 10, 5).needs(ContextKey.FILE_OPEN)
                        .blockedWhen(() -> editor() instanceof JavaEditor ? null : NO_JAVA),
                Command.of("lineNumbers", "Original or Decompiled Line Numbers", kit.look::nextNumbers).in(Menu.VIEW, 10, 6),
                Command.of("realign", "Align to Original Lines", () -> classFile().align()).in(Menu.VIEW, 10, 7).needs(ContextKey.CLASS_OPEN)
                        .checked(() -> classFile() != null && classFile().isAligned()).blockedWhen(() -> classFile().cannotAlign()),

                texts("foldAll", "Collapse All Code", t -> t.code.foldAll(true)).icon("collapse").in(Menu.VIEW, 20, 1),
                texts("unfoldAll", "Expand All Code", t -> t.code.foldAll(false)).icon("expand").in(Menu.VIEW, 20, 2),
                texts("quickInfo", "Quick Info", TextPane::showInfo).icon("info").in(Menu.VIEW, 20, 3),

                Command.of("zoomIn", "Zoom In", () -> zoom(1)).in(Menu.VIEW, 40, 1),
                Command.of("zoomOut", "Zoom Out", () -> zoom(-1)).in(Menu.VIEW, 40, 2),
                Command.of("zoomReset", "Normal Size", () -> zoom(0)).in(Menu.VIEW, 40, 3),

                Command.of("gotoLine", "Go to Line…", () -> pane().askWhere()).in(Menu.NAVIGATE, 20, 1).needs(ContextKey.FILE_OPEN)
                        .blockedWhen(() -> pane() == null ? READING : pane().cannotAskWhere()),
                Command.of("structurePopup", "File Structure…", () -> ((JavaEditor) editor()).chooseMember()).icon("structure").in(Menu.NAVIGATE, 20, 2)
                        .needs(ContextKey.FILE_OPEN).blockedWhen(() -> editor() instanceof JavaEditor j ? j.cannotChooseMember() : NO_JAVA),
                texts("declaration", "Go to Declaration", t -> t.follow(t.offset(), How.KEEP)).in(Menu.NAVIGATE, 20, 3),
                Command.of("implementation", "Go to Implementation", this::implementations).in(Menu.NAVIGATE, 20, 4).needs(ContextKey.FILE_OPEN)
                        .blockedWhen(() -> editor() instanceof JavaEditor ? null : NO_JAVA),
                Command.of("switchEngine", "Switch Engine…", () -> classFile().chooseEngine()).icon("engine").in(Menu.TOOLS, 10, 2).needs(ContextKey.CLASS_OPEN),
                Command.of("redecompile", "Decompile Open Tabs Again", this::again).icon("refresh").in(Menu.TOOLS, 10, 4)
                        .blockedWhen(() -> classes().findAny().isEmpty() ? "No class is open" : null));
    }

    private Stream<ClassFileEditor> classes() {
        return all().filter(ClassFileEditor.class::isInstance).map(ClassFileEditor.class::cast);
    }

    /** With the engine and the options that new tabs get. */
    private void again() {
        List<ClassFileEditor> open = classes().toList();
        open.forEach(ClassFileEditor::again);
        kit.services.messages().status(Texts.count(open.size(), "class is", "classes are") + " decompiled again with " + engineName(kit.lens.settings().engine));
    }

    private Command searching(String id, String label, Consumer<Pane> run) {
        return Command.of(id, label, () -> run.accept(pane())).needs(ContextKey.FILE_OPEN).blockedWhen(() -> pane() == null ? READING : pane().cannotFind());
    }

    private Command texts(String id, String label, Consumer<TextPane> run) {
        return Command.of(id, label, () -> run.accept(text())).needs(ContextKey.FILE_OPEN).blockedWhen(() -> pane() == null ? READING
                : text() == null ? editor().main() == View.HEX || editor().main() == View.IMAGE ? "This file has no text" : "Switch to the text first"
                : text().notReady());
    }

    /** One of the ways to look at the file. {@code showSource} also stands for text and pictures. */
    private Command view(String id, String label) {
        return Command.of(id, label, () -> editor().switchTo(viewOf(id))).needs(ContextKey.FILE_OPEN)
                .choice(() -> editor() != null && editor().view() != null && editor().view().command.equals(id))
                .blockedWhen(() -> editor().view() == null ? READING : viewOf(id) != null ? null
                        : id.equals("showBytecode") ? "Only a class has bytecode"
                        : id.equals("showPreview") ? "Only a Markdown file has a preview" : "This file has only bytes");
    }

    private View viewOf(String command) {
        for (View v : View.values()) {
            if (v.command.equals(command) && editor().has(v)) {
                return v;
            }
        }
        return null;
    }

    private String noBookmark() {
        Pane p = pane();
        if (p == null) {
            return READING;
        }
        View main = editor().main();
        return main == View.HEX || main == View.IMAGE ? "Only lines of text can have a bookmark"
                : text() == null || !text().hasBookmarks() ? TextPane.NO_BOOKMARK : p.notReady();
    }

    private void zoom(int step) {
        if (pane() == null) {
            kit.look.zoom(step);
        } else {
            pane().zoom(step);
        }
    }

    private void toggleSource() {
        if (editor() instanceof SourceFileEditor s) {
            s.showDecompiled();
        } else {
            classFile().showOriginal();
        }
    }

    private void copyName(boolean member) {
        kit.copy(editor() instanceof JavaEditor j ? j.reference(member) : editor().key());
    }

    private void implementations() {
        Sym s = ((JavaEditor) editor()).symbol();
        if (s == null) {
            kit.hint(Symbols.NO_SYMBOL);
            return;
        }
        WorkspaceIndex index = kit.lens.workspace().index();
        kit.later(Priority.NAVIGATE, () -> Symbols.implementations(index, s), found -> {
            if (found.isEmpty()) {
                kit.hint("No implementations of " + Symbols.shortName(s));
            } else {
                kit.workbench.navigator().open(found, "Implementations of " + Symbols.shortName(s), How.KEEP);
            }
        });
    }
}
