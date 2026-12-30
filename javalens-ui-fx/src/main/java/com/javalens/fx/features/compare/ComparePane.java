package com.javalens.fx.features.compare;

import com.javalens.api.decompile.DecompilerEngine;
import com.javalens.core.RecompileCheck;
import com.javalens.core.SourceDocument;
import com.javalens.core.TaskScheduler.Priority;
import com.javalens.fx.components.Availability;
import com.javalens.fx.components.Buttons;
import com.javalens.fx.components.Chips;
import com.javalens.fx.components.InfoCard;
import com.javalens.fx.components.Menus;
import com.javalens.fx.components.StateView;
import com.javalens.fx.components.Texts;
import com.javalens.fx.components.Tone;
import com.javalens.fx.components.code.CodeOptions;
import com.javalens.fx.components.code.CodeView;
import com.javalens.fx.components.code.LineNumbers;
import com.javalens.fx.theme.AppTheme;
import com.javalens.ui.common.compare.Output;
import com.javalens.ui.common.editor.EditorPrefs;
import com.javalens.ui.common.editor.Frames;
import com.javalens.ui.common.platform.Messages;
import com.javalens.ui.common.text.CodeDocument;
import com.javalens.ui.common.text.Language;
import com.javalens.ui.common.text.LineIndex;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;

/** One column: an engine and what it made of the class. */
final class ComparePane extends BorderPane {
    static final String BYTECODE = "bytecode";

    private record Loaded(Output output, CodeDocument text, byte[] bytes) {
    }

    private record Frame(Frames.FrameInfo at, String method) {
    }

    private final CompareEditor editor;
    private final StateView state;
    final CodeView code = new CodeView(AppTheme.codeColors(AppTheme.palette()));
    private final MenuButton engines;
    private final Label time = Texts.caption("");
    private final HBox facts = new HBox();
    private Node difference;
    private Node compiles;
    private Node method;
    private final VBox frame = new VBox();
    private final Button close;
    private String engine;
    private volatile Loaded loaded;
    private int asked;
    private volatile int asking;
    /** An engine that gets more time. */
    private CompletableFuture<Loaded> patient;

    ComparePane(CompareEditor editor, String engine) {
        this.editor = editor;
        this.engine = engine;
        state = new StateView(code);
        engines = Buttons.dropDown(editor.name(engine), "engine", "Engine of this column", this::engineItems);
        engines.getStyleClass().add("flat");
        engines.setMinWidth(Region.USE_PREF_SIZE);
        time.setMinWidth(0);
        close = Buttons.icon("close", "Close this column", () -> editor.remove(this));
        Region space = new Region();
        HBox.setHgrow(space, javafx.scene.layout.Priority.ALWAYS);
        HBox head = new HBox(engines, time, space, close);
        head.getStyleClass().add("jl-compare-head");
        facts.getStyleClass().add("jl-compare-facts");
        frame.getStyleClass().add("jl-compare-frame");
        setTop(new VBox(head, facts));
        setCenter(state);
        setBottom(frame);
        setMinSize(0, 0);
        noFrame();
        code.setMenu(this::menu);
        code.setOnCaret(() -> {
            editor.caretMoved(this);
            askFrame();
        });
        code.setOnScroll(() -> editor.scrolled(this));
        look();
        load();
    }

    void look() {
        EditorPrefs p = EditorPrefs.of(editor.settings());
        // The original lines are what the columns have in common; a second number would take room from narrow columns.
        LineNumbers numbers = output() == null || output().hasLines() ? LineNumbers.ORIGINAL : LineNumbers.DECOMPILED;
        code.setColors(AppTheme.codeColors(AppTheme.palette()));
        // No folds and hints: they would move lines that belong beside each other.
        code.setOptions(new CodeOptions(numbers, false, p.indentGuides(), p.bracketPairs(), 0, false, 0));
        code.setFontSize(editor.settings().editorFontSize);
    }

    private void facts() {
        facts.getChildren().setAll(Stream.of(difference, compiles, method).filter(Objects::nonNull).toList());
    }

    String engine() {
        return engine;
    }

    /** What the engine made, or null while it works and when it failed. */
    Output output() {
        return loaded == null ? null : loaded.output();
    }

    boolean isJava() {
        return loaded != null && loaded.output().source().java();
    }

    void setClosable(boolean on) {
        Availability.set(close, on ? null : "Two columns are the least to compare");
    }

    // ------------------------------------------------------------------ the engine

    private List<MenuItem> engineItems() {
        List<MenuItem> all = new ArrayList<>();
        for (DecompilerEngine e : editor.engines()) {
            MenuItem i = Menus.choice(e.displayName(), e.id().equals(engine), () -> setEngine(e.id()));
            all.add(Menus.unavailable(i, !e.id().equals(engine) && editor.shows(e.id()) ? "It has a column already" : null));
        }
        return all;
    }

    private void setEngine(String id) {
        if (!id.equals(engine)) {
            engine = id;
            engines.setText(editor.name(id));
            load();
        }
    }

    private void load() {
        load(false);
    }

    /** @param patiently the engine may take minutes: the user would rather wait */
    private void load(boolean patiently) {
        stop();
        int me = ++asked;
        String id = engine;
        loaded = null;
        code.setAccessibleText("Code from " + editor.name(id));
        time.setText("");
        difference = compiles = method = null;
        facts();
        noFrame();
        editor.changed();
        if (patiently) {
            state.showLoading(editor.name(id) + " is working on this class. That can take a few minutes.", this::stop);
            patient = editor.services().tasks().run("Decompiling " + editor.entry().name() + " with " + editor.name(id), Priority.DECOMPILE,
                    t -> read(id, true, t::isStopped));
            patient.whenComplete((l, error) -> editor.services().ui().execute(() -> answer(me, l, error)));
        } else {
            state.showLoading(editor.name(id) + " is reading the class…", null);
            editor.services().later(Priority.DECOMPILE, () -> read(id, false, () -> false), l -> answer(me, l, null), error -> answer(me, null, error));
        }
    }

    private Loaded read(String id, boolean patiently, BooleanSupplier stop) throws Exception {
        SourceDocument d = editor.lens().sources().decompileWith(editor.entry(), id, patiently, stop);
        return new Loaded(new Output(d), CodeDocument.of(d.java() ? Language.JAVA : Language.BYTECODE, d.text(), d.lineMap().toArray()),
                d.java() ? null : editor.entry().open().readAll());
    }

    private void answer(int me, Loaded l, Throwable error) {
        if (me != asked) {
            return;
        }
        patient = null;
        if (l != null) {
            show(l);
            return;
        }
        Throwable cause = error instanceof CompletionException && error.getCause() != null ? error.getCause() : error;
        if (cause instanceof TimeoutException || cause instanceof CancellationException) {
            time.setText("not finished");
            state.showEmpty("warning", editor.name(engine) + (cause instanceof TimeoutException ? " ran out of time on this class." : " was stopped."),
                    "Give it more time", () -> load(true));
        } else {
            time.setText("failed");
            state.showError(editor.name(engine) + " can't read this class: " + Messages.reason(cause), this::load);
        }
        editor.changed();
    }

    /** Ends the long wait, if there is one. */
    void stop() {
        if (patient != null) {
            patient.cancel(false);
        }
    }

    private void show(Loaded l) {
        SourceDocument d = l.output().source();
        time.setText(!d.java() ? "exact" : d.fromCache() ? "cached" : Texts.count(d.millis()) + " ms");
        code.setDocument(l.text()); // while nothing is loaded, or its caret would count as the user's
        loaded = l;
        look();
        state.showContent();
        editor.arrived(this);
        if (d.java()) {
            compile(d);
        }
    }

    private void compile(SourceDocument d) {
        int me = asked;
        editor.services().later(Priority.NAVIGATE, () -> Recompiling.run(editor.services(), d), r -> {
            if (me == asked && r.available()) {
                show(d, r);
            }
        }, error -> { });
    }

    private void show(SourceDocument d, RecompileCheck.Result r) {
        compiles = r.ok() ? Chips.chip("Recompiles", Tone.SUCCESS)
                : Buttons.quiet(Recompiling.errors(r), "warning", () -> Recompiling.show(editor.workbench(), d, r, line -> {
            code.goTo(line - 1, 0, true);
            code.requestFocus();
        }));
        facts();
    }

    // ------------------------------------------------------------------ against the first column

    /** @param count differences to the first column with Java code; -1 when there is nothing to compare with */
    void setDifferences(int count, BitSet lines) {
        code.setDifferences(lines);
        difference = count < 0 ? null : count == 0 ? Chips.chip("Identical", Tone.SUCCESS)
                : Chips.chip(Texts.count(count, "difference", "differences"), Tone.INFO);
        facts();
    }

    /** Line of the original source at the caret, or of the first statement after it; 0 when there is none and at the very top. */
    int original() {
        Output o = output();
        return o == null || code.caretLine() == 0 ? 0 : o.originalOf(o.mappedFrom(code.caretLine() + 1));
    }

    // ------------------------------------------------------------------ under the bytecode

    private void noFrame() {
        asking++;
        frame.getChildren().clear();
        frame.setVisible(false);
        frame.setManaged(false);
    }

    /** What is in the local variables and on the stack before the instruction at the caret. */
    private void askFrame() {
        Loaded l = loaded;
        if (l == null || l.bytes() == null) {
            return;
        }
        int me = ++asking;
        LineIndex li = l.text().lines();
        int line = code.caretLine();
        editor.services().later(Priority.NAVIGATE, () -> {
            var m = me != asking ? null : Frames.methodAt(l.text().text(), l.bytes(), li.start(line));
            return new Frame(m == null ? null : Frames.frameAt(l.text().text(), l.bytes(), li.start(line), li.line(line).strip()),
                    m == null ? "" : "max stack " + m.maxStack() + " · locals " + m.maxLocals());
        }, f -> {
            if (me != asking) {
                return;
            }
            method = f.method().isEmpty() ? null : Texts.caption(f.method());
            facts();
            if (f.at() == null) {
                noFrame();
            } else {
                frame.getChildren().setAll(new InfoCard("Frame at " + f.at().insn(), List.of("Locals: " + f.at().locals(), "Stack: " + f.at().stack()), List.of()));
                frame.setVisible(true);
                frame.setManaged(true);
            }
        }, error -> { });
    }

    private List<MenuItem> menu() {
        return List.of(Menus.item("open", "Open in the Editor", null, () -> editor.open(this)), Menus.line(),
                Menus.item("arrow-down", "Next Difference", "Alt+Down", () -> editor.step(1)),
                Menus.item("arrow-up", "Previous Difference", "Alt+Up", () -> editor.step(-1)), Menus.line(),
                Menus.item("copy", "Copy", "Ctrl+C", code::copy), Menus.item(null, "Select All", "Ctrl+A", code::selectAll));
    }
}
