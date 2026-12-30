package com.javalens.fx.features.editor;

import com.javalens.api.decompile.DecompilerEngine;
import com.javalens.api.vfs.Entry;
import com.javalens.core.OriginalSources;
import com.javalens.core.SourceDocument;
import com.javalens.core.TaskScheduler.Priority;
import com.javalens.decompiler.DecompileService;
import com.javalens.fx.components.Buttons;
import com.javalens.fx.components.InfoBar;
import com.javalens.fx.components.Menus;
import com.javalens.fx.components.Tone;
import com.javalens.fx.workbench.EditorArea.How;
import com.javalens.ui.common.editor.ClassFacts;
import com.javalens.ui.common.editor.Place;
import com.javalens.ui.common.platform.Messages;
import com.javalens.ui.common.text.CodeDocument;
import com.javalens.ui.common.text.Language;
import javafx.scene.control.Button;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.RejectedExecutionException;

/** A class: its decompiled source, its bytecode and its bytes. */
final class ClassFileEditor extends JavaEditor {
    private record Loaded(SourceDocument doc, CodeDocument text) {
    }

    /** What is known about the original source: it is here, or it may be looked for. */
    private record Original(OriginalSources.Found found, boolean mayFind) {
        static final Original NONE = new Original(null, false);
    }

    /** Only for this class; the status bar has the one for new tabs. */
    private String engine;
    private final MenuButton engines;
    private int asked;
    private Original original = Original.NONE;
    private boolean unreadable;
    /** An engine that gets more time, while what is there stays readable. */
    private CompletableFuture<Loaded> patient;

    ClassFileEditor(Kit kit, Entry entry) {
        super(kit, entry);
        engine = kit.lens.settings().engine;
        engines = Buttons.dropDown(engineName(engine), "engine", "Decompiler for this class", engineItems());
        engines.setOnShowing(e -> engines.getItems().setAll(engineItems()));
        engines.getStyleClass().add("flat");
        engines.setMinWidth(MenuButton.USE_PREF_SIZE);
        addTool(engines);
    }

    @Override
    void start() {
        setViews(View.SOURCE, View.BYTECODE, View.HEX);
        load(false);
    }

    @Override
    Pane make(View v) {
        return switch (v) {
            case BYTECODE -> new BytecodePane(this);
            case HEX -> new HexPane(this, null);
            default -> new JavaPane(this);
        };
    }

    // ------------------------------------------------------------------ decompiling

    /** @param again true to run engines that have failed on this class before */
    private void load(boolean again) {
        stopWaiting();
        int me = ++asked;
        String id = engine;
        JavaPane p = source();
        p.state.showLoading("Decompiling " + entry.name() + " with " + engineName(id) + "…", null);
        // The service also prepares the classes beside this one, so they open at once.
        CompletableFuture<SourceDocument> reading;
        try {
            reading = kit.lens.sources().decompileAsync(entry, id, again);
        } catch (RejectedExecutionException e) {
            return; // JavaLens is closing
        }
        reading.thenApply(ClassFileEditor::look)
                .whenComplete((l, error) -> kit.services.ui().execute(() -> {
                    if (isClosed() || me != asked) {
                        return;
                    }
                    if (error != null) {
                        failed(error);
                    } else {
                        show(l);
                    }
                }));
    }

    private static Loaded look(SourceDocument d) {
        return new Loaded(d, TextPane.firstLook(Language.JAVA, d.text(), d.lineMap().toArray()));
    }

    private void show(Loaded l) {
        unreadable = false;
        source().show(l.doc(), l.text());
        findOriginal();
        facts();
        changed();
    }

    /** The engine ran out of time and the user would rather wait. What is there now can be read until it is done. */
    private void giveMoreTime() {
        stopWaiting();
        int me = ++asked;
        String id = engine;
        patient = kit.services.tasks().run("Decompiling " + entry.name(), Priority.DECOMPILE,
                t -> look(kit.lens.sources().decompilePatiently(entry, id, t::isStopped)));
        setBar(new InfoBar(Tone.INFO, engineName(id) + " is working on this class. That can take a few minutes.",
                List.of(Buttons.link("Stop", this::stopWaiting)), null));
        focus();
        patient.whenComplete((l, error) -> kit.services.ui().execute(() -> {
            if (isClosed() || me != asked) {
                return;
            }
            patient = null;
            if (l != null) {
                comeBackTo(source());
                show(l);
            } else {
                facts();
                if (!(error instanceof CancellationException)) {
                    kit.services.messages().error("Can't decompile " + entry.name() + ": " + Messages.reason(error), error);
                }
            }
        }));
    }

    private void stopWaiting() {
        if (patient != null) {
            patient.cancel(false);
            patient = null;
        }
    }

    @Override
    public void closed() {
        stopWaiting();
        super.closed();
    }

    /** The service has tried all engines, so another one is no way out. The bytes can always be seen. */
    private void failed(Throwable error) {
        unreadable = true;
        setBar(null);
        Runnable retry = () -> load(true);
        List<Button> others = List.of(Buttons.normal("Show bytes", () -> switchTo(View.HEX)));
        if (error instanceof DecompileService.NoEngineException || error.getCause() instanceof DecompileService.NoEngineException) {
            Throwable none = error instanceof DecompileService.NoEngineException ? error : error.getCause();
            source().state.showError("No engine can decompile this class. The file may be damaged.",
                    ((DecompileService.NoEngineException) none).failures(), retry, others);
        } else {
            source().state.showError("This class can't be read: " + Messages.reason(error), List.of(), retry, others);
        }
        changed();
    }

    @Override
    public boolean isUnreadable() {
        return unreadable;
    }

    /** Decompiles again, after a setting has changed. The caret stays at the same line of the source. */
    void reload() {
        if (view() == null) {
            return; // it was never in front, so nothing is read yet
        }
        comeBackTo(source());
        load(false);
    }

    /** The next text goes to the line that is in front now. */
    private static void comeBackTo(JavaPane p) {
        if (p.isReady()) {
            Place keep = p.elsewhere() != null ? p.elsewhere() : p.place();
            p.unready();
            p.go(keep);
        }
    }

    // ------------------------------------------------------------------ the engine

    private String engineName(String id) {
        return kit.lens.engines().byId(id).map(DecompilerEngine::displayName).orElse(id);
    }

    String engine() {
        return engine;
    }

    private List<MenuItem> engineItems() {
        return kit.lens.engines().javaEngines().stream()
                .map(e -> (MenuItem) Menus.choice(e.displayName() + "  " + e.version(), e.id().equals(engine), () -> setEngine(e.id()))).toList();
    }

    /** With the default engine, whatever was chosen for this class before. */
    void again() {
        engine = kit.lens.settings().engine;
        engines.setText(engineName(engine));
        reload();
    }

    private void setEngine(String id) {
        if (!id.equals(engine)) {
            engine = id;
            engines.setText(engineName(id));
            reload();
        }
        switchTo(View.SOURCE);
    }

    void chooseEngine() {
        engines.requestFocus();
        engines.show();
    }

    // ------------------------------------------------------------------ the bar

    boolean isAligned() {
        SourceDocument d = document();
        return d != null && kit.lens.settings().realignEngines.contains(d.engineId());
    }

    /** Why the lines can't be aligned, or null. */
    String cannotAlign() {
        SourceDocument d = document();
        return d == null ? noCode() : !d.java() ? "Only Java code can be aligned" : d.lineMap().isEmpty() ? "The class has no line numbers" : null;
    }

    /** Aligns, or stops aligning, the code of this class and all others from its engine. */
    void align() {
        String id = document().engineId();
        boolean aligned = !isAligned();
        kit.services.preferences().change(s -> {
            if (aligned) {
                s.realignEngines.add(id);
            } else {
                s.realignEngines.remove(id);
            }
        });
        kit.lens.usages().clear(); // it remembers lines of the code
        kit.editors().editors().forEach(e -> {
            if (e instanceof ClassFileEditor c && (c == this || c.document() != null && c.document().engineId().equals(id))) {
                c.reload();
            }
        });
        kit.hint(aligned ? "Every line stands where it was in the original source (" + engineName(id) + ")" : "Lines are no longer aligned (" + engineName(id) + ")");
    }

    /** Says how the code was made and what else can be done with it. */
    private void facts() {
        SourceDocument d = document();
        boolean trouble = !d.failures().isEmpty();
        if (kit.factsHidden && !trouble) {
            setBar(null);
            return;
        }
        List<Button> actions = new ArrayList<>();
        if (ClassFacts.needsTime(d)) {
            actions.add(Buttons.link("Give it more time", this::giveMoreTime));
        }
        if (trouble) {
            actions.add(link("Compare engines", "compare"));
        }
        if (cannotAlign() == null) {
            actions.add(link(isAligned() ? "Undo line alignment" : "Align to original lines", "realign"));
        }
        if (original.found() != null) {
            actions.add(link("Original source", "toggleSource"));
        } else if (original.mayFind()) {
            actions.add(link("Find original source", "toggleSource"));
        }
        setBar(new InfoBar(trouble ? Tone.WARNING : Tone.INFO, ClassFacts.line(d), actions, () -> {
            kit.factsHidden = true;
            kit.editors().editors().forEach(e -> {
                if (e instanceof ClassFileEditor c) {
                    c.setBar(null);
                }
            });
            focus();
        }));
    }

    private Button link(String text, String command) {
        return Buttons.link(text, () -> kit.services.commands().run(command));
    }

    // ------------------------------------------------------------------ the original source

    private void findOriginal() {
        SourceDocument d = document();
        OriginalSources sources = kit.lens.originalSources();
        later(Priority.SEARCH, () -> {
            OriginalSources.Found found = sources.findLocal(d.internalName(), entry).orElse(null);
            return new Original(found, found == null && sources.mayDownload(d.internalName(), entry));
        }, o -> {
            if (document() == d && !o.equals(original)) {
                original = o;
                facts();
            }
        }, error -> { });
    }

    /** Opens the source file at the same line. When it isn't here, it is looked for; before the first time the user is asked. */
    void showOriginal() {
        SourceDocument d = document();
        if (d == null) {
            kit.hint(noCode());
        } else if (original.found() != null) {
            int line = pane().originalLine();
            kit.editors().open(original.found().entry(), new Place.Line(Math.max(1, line)), How.KEEP);
        } else if (!original.mayFind()) {
            kit.hint("No original source for " + d.simpleName() + ". Open its sources jar, or allow downloads in Settings › Sources.");
        } else if (kit.lens.settings().mavenSources) {
            download(d);
        } else {
            kit.askForDownload(() -> download(d));
        }
    }

    private void download(SourceDocument d) {
        kit.hint("Looking for the sources of " + d.simpleName() + "…");
        later(Priority.SEARCH, () -> kit.lens.originalSources().download(d.internalName(), entry), found -> {
            if (found.isEmpty()) {
                kit.hint("No sources jar was found for " + d.simpleName());
                findOriginal(); // it isn't offered again
            } else {
                original = new Original(found.get(), false);
                facts();
                showOriginal();
            }
        }, error -> kit.services.messages().error("The sources can't be downloaded: " + Messages.reason(error), error));
    }

    // ------------------------------------------------------------------ for the status bar

    /** "Java 17", or null. */
    String release() {
        SourceDocument d = document();
        return d == null ? null : "Java " + d.javaRelease();
    }
}
