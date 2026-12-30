package com.javalens.fx.features.compare;

import com.javalens.api.decompile.DecompilerEngine;
import com.javalens.api.vfs.Entry;
import com.javalens.core.JavaLens;
import com.javalens.core.Settings;
import com.javalens.fx.components.Availability;
import com.javalens.fx.components.Buttons;
import com.javalens.fx.components.Columns;
import com.javalens.fx.components.Fields;
import com.javalens.fx.components.GlyphView;
import com.javalens.fx.components.InfoBar;
import com.javalens.fx.components.Menus;
import com.javalens.fx.components.StateView;
import com.javalens.fx.components.Texts;
import com.javalens.fx.components.Tone;
import com.javalens.fx.workbench.Editor;
import com.javalens.fx.workbench.EditorArea.How;
import com.javalens.fx.workbench.Workbench;
import com.javalens.ui.common.compare.Output;
import com.javalens.ui.common.editor.EntryKey;
import com.javalens.ui.common.editor.Place;
import com.javalens.ui.common.icons.Glyph;
import com.javalens.ui.common.platform.Services;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.TreeSet;
import java.util.stream.Stream;

/** A class as several engines see it. Lines from the same line of the original source are kept beside each other. */
final class CompareEditor implements Editor {
    private static final int MOST = 3;
    /** Narrower than this, a column shows too little of its lines. */
    private static final double LEAST = 330;
    /** Narrower than this, the switches of the toolbar are in a menu. */
    private static final double NARROW = 760;
    /** Too narrow even for the number of differences. */
    private static final double NARROWEST = 420;
    private static final String VIEW = "COMPARE";

    private final Workbench workbench;
    private final Comparison input;
    private final List<ComparePane> panes = new ArrayList<>();
    private final Columns columns = new Columns();
    private final BorderPane node = new BorderPane();
    private final VBox top;
    private final CheckBox sync = Fields.check("Scroll together", true, on -> {
        if (on) {
            align(front());
        }
    });
    private final CheckBox highlight = Fields.check("Highlight differences", true, on -> compare());
    private final Label summary = Texts.muted("");
    private final Button next = Buttons.icon("arrow-down", "Next difference", "Alt+Down", () -> step(1));
    private final Button previous = Buttons.icon("arrow-up", "Previous difference", "Alt+Up", () -> step(-1));
    private final Button add = Buttons.quiet("Add column", "plus", this::add);
    private final MenuButton more;
    private final Label where = Texts.caption(" ");
    private ComparePane front;
    /** Lines of the original source of which not all engines say the same. */
    private List<Integer> differences = List.of();
    /** Line of the original source to go to in the columns that aren't ready yet; 0 for the top. */
    private int wanted;
    /** The program moves carets and texts now, not the user. */
    private boolean moving;
    private InfoBar noLines;

    CompareEditor(Workbench w, Comparison input) {
        workbench = w;
        this.input = input;
        more = Buttons.iconMenu("ellipsis", "More actions", this::options);
        Label name = Texts.strong(simpleName());
        name.setMinWidth(24);
        Label folder = Texts.caption(where());
        folder.setMinWidth(0);
        folder.setPrefWidth(0); // it gets what is left, so the name stays whole
        folder.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(folder, Priority.ALWAYS);
        for (Region r : List.of(sync, highlight, add, summary)) {
            r.setMinWidth(Region.USE_PREF_SIZE);
        }
        HBox bar = new HBox(new GlyphView(Glyph.of(input.entry())), name, folder, summary, previous, next, sync, highlight, add, more);
        bar.getStyleClass().add("jl-compare-bar");
        top = new VBox(bar);
        HBox status = new HBox(where);
        status.getStyleClass().add("jl-compare-status");
        node.setTop(top);
        node.setCenter(columns);
        node.setBottom(status);
        node.setMinSize(0, 0);
        node.widthProperty().addListener((o, was, now) -> arrangeBar());
        node.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (e.isAltDown() && !e.isControlDown() && !e.isShiftDown() && (e.getCode() == KeyCode.DOWN || e.getCode() == KeyCode.UP)) {
                step(e.getCode() == KeyCode.DOWN ? 1 : -1);
                e.consume();
            }
        });
        // The user's engine, the first other one that makes Java, and the bytecode.
        String first = settings().engine;
        List<String> ids = new ArrayList<>(List.of(first));
        lens().engines().javaEngines().stream().map(DecompilerEngine::id).filter(i -> !i.equals(first)).findFirst().ifPresent(ids::add);
        double room = w.editors().getWidth() / (w.editors().isSplit() ? 2 : 1);
        if (ids.size() < 2 || room == 0 || room >= MOST * LEAST) {
            ids.add(ComparePane.BYTECODE); // else it is one click away
        }
        ids.forEach(i -> panes.add(new ComparePane(this, i)));
        front = panes.get(0);
        arrange();
    }

    // ------------------------------------------------------------------ for the columns

    Workbench workbench() {
        return workbench;
    }

    Services services() {
        return workbench.services();
    }

    JavaLens lens() {
        return services().lens();
    }

    Settings settings() {
        return services().preferences().get();
    }

    Entry entry() {
        return input.entry();
    }

    List<DecompilerEngine> engines() {
        return lens().engines().all();
    }

    String name(String engine) {
        return lens().engines().byId(engine).map(DecompilerEngine::displayName).orElse(engine);
    }

    boolean shows(String engine) {
        return panes.stream().anyMatch(p -> p.engine().equals(engine));
    }

    void look() {
        panes.forEach(ComparePane::look);
    }

    // ------------------------------------------------------------------ the columns

    private void arrange() {
        columns.show(panes);
        panes.forEach(p -> p.setClosable(panes.size() > 2));
        arrangeBar();
    }

    private boolean canAdd() {
        return panes.size() < MOST && engines().stream().anyMatch(e -> !shows(e.id()));
    }

    private void arrangeBar() {
        boolean narrow = node.getWidth() > 0 && node.getWidth() < NARROW;
        inBar(more, narrow);
        inBar(sync, !narrow);
        inBar(highlight, !narrow);
        inBar(summary, node.getWidth() == 0 || node.getWidth() >= NARROWEST);
        inBar(add, !narrow && canAdd());
    }

    private static void inBar(Node n, boolean on) {
        n.setVisible(on);
        n.setManaged(on);
    }

    private List<MenuItem> options() {
        List<MenuItem> m = new ArrayList<>(List.of(Menus.check(sync.getText(), sync.isSelected(), sync::setSelected),
                Menus.check(highlight.getText(), highlight.isSelected(), highlight::setSelected)));
        if (canAdd()) {
            m.add(Menus.item("plus", "Add Column", null, this::add));
        }
        return m;
    }

    private void add() {
        Stream.concat(Stream.of(ComparePane.BYTECODE), engines().stream().map(DecompilerEngine::id)).filter(i -> !shows(i)).findFirst().ifPresent(i -> {
            wanted = front.original();
            panes.add(new ComparePane(this, i));
            arrange();
            panes.get(panes.size() - 1).code.requestFocus();
        });
    }

    void remove(ComparePane p) {
        panes.remove(p);
        p.stop();
        front = p == front ? panes.get(0) : front;
        arrange();
        compare();
        front.code.requestFocus();
    }

    /** The front column is the one the user was in last. */
    private ComparePane front() {
        panes.stream().filter(p -> StateView.hasKeyboard(p)).findFirst().ifPresent(p -> front = p);
        return front;
    }

    /** A column shows something else, or nothing for now. */
    void changed() {
        if (front != null) { // else it is still being made
            compare();
        }
    }

    /** A column has its text. It goes to where the others are. */
    void arrived(ComparePane p) {
        compare();
        int line = wanted > 0 ? wanted : front() != p ? front.original() : 0;
        if (line > 0) {
            show(p, line);
        }
        showWhere();
    }

    // ------------------------------------------------------------------ differences

    private void compare() {
        List<ComparePane> java = panes.stream().filter(ComparePane::isJava).toList();
        TreeSet<Integer> all = new TreeSet<>();
        for (int i = 0; i < java.size(); i++) {
            ComparePane p = java.get(i);
            boolean possible = i > 0 && java.get(0).output().hasLines() && p.output().hasLines();
            List<Integer> d = possible ? Output.differences(java.get(0).output(), p.output()) : List.of();
            all.addAll(d);
            p.setDifferences(possible ? d.size() : -1, highlight.isSelected() ? p.output().linesOf(d) : new BitSet());
        }
        differences = List.copyOf(all);
        if (java.size() > 1 && highlight.isSelected()) {
            java.get(0).code.setDifferences(java.get(0).output().linesOf(all));
        }
        noLines(java.stream().anyMatch(p -> !p.output().hasLines()));
        String why = java.size() < 2 ? "Two columns with Java code are needed for this" : differences.isEmpty() ? "There are no differences" : null;
        Availability.set(next, why);
        Availability.set(previous, why);
        showSummary();
    }

    private void noLines(boolean on) {
        if (on && noLines == null) {
            noLines = new InfoBar(Tone.WARNING, "This class was compiled without line numbers, so its lines can't be put beside each other.", List.of(), null);
            top.getChildren().add(noLines);
        } else if (!on && noLines != null) {
            top.getChildren().remove(noLines);
            noLines = null;
        }
    }

    private void showSummary() {
        int at = differences.indexOf(front == null ? 0 : front.original());
        summary.setText(differences.isEmpty() ? "" : at < 0 ? Texts.count(differences.size(), "difference", "differences")
                : "Difference " + (at + 1) + " of " + Texts.count(differences.size()));
    }

    /** To the next difference after the caret, or the one before it. After the last one comes the first. */
    void step(int way) {
        if (differences.isEmpty()) {
            return;
        }
        int here = front().original();
        Integer to = way > 0 ? new TreeSet<>(differences).higher(here) : new TreeSet<>(differences).lower(here);
        show(to != null ? to : differences.get(way > 0 ? 0 : differences.size() - 1));
    }

    // ------------------------------------------------------------------ moving together

    /** Goes to a line of the original source in every column. */
    private void show(int original) {
        panes.forEach(p -> show(p, original));
        moving = true;
        align(front);
        moving = false;
        showWhere();
    }

    private void show(ComparePane p, int original) {
        int line = p.output() == null ? 0 : p.output().lineOf(original);
        if (line > 0) {
            moving = true;
            p.code.goTo(line - 1, 0, false);
            moving = false;
        }
    }

    void caretMoved(ComparePane p) {
        if (moving || p.output() == null) {
            return;
        }
        front = p;
        wanted = 0;
        int original = p.output().originalOf(p.code.caretLine() + 1);
        if (original > 0 && sync.isSelected()) {
            panes.stream().filter(o -> o != p).forEach(o -> show(o, original));
            align(p);
        }
        showWhere();
    }

    void scrolled(ComparePane p) {
        if (!moving && sync.isSelected()) {
            align(p);
        }
    }

    /** Scrolls the other columns so that the line at the caret is as high in all of them; without the caret in view, the line at a third of the height. */
    private void align(ComparePane p) {
        if (p.output() == null) {
            return;
        }
        double height = p.code.getHeight();
        int line = p.code.caretLine();
        double y = p.code.topOf(line);
        if (y < 0 || y >= height || p.output().originalOf(line + 1) == 0) {
            line = p.code.lineAt(height / 3);
            y = p.code.topOf(line);
        }
        boolean before = moving;
        moving = true;
        for (ComparePane o : panes) {
            int beside = o == p || o.output() == null ? 0 : o.output().beside(p.output(), line + 1);
            if (beside > 0) {
                o.code.scrollSoThat(beside - 1, y);
            }
        }
        moving = before;
    }

    private void showWhere() {
        showSummary();
        int original = front.output() == null ? 0 : front.output().originalOf(front.code.caretLine() + 1);
        String label = panes.stream().filter(p -> p.output() != null && !p.isJava()).map(p -> p.output().labelAt(p.output().lineOf(original))).findFirst().orElse("");
        where.setText(original == 0 ? "No line of the original source" : "Line " + Texts.count(original) + " of the original source"
                + (label.isEmpty() ? "" : " · bytecode from " + label));
        workbench.editors().caretMoved(this);
    }

    /** The same line in an ordinary tab. */
    void open(ComparePane p) {
        int original = p.original();
        workbench.editors().open(entry(), original == 0 ? null : new Place.Original(original), How.KEEP);
        if (p.engine().equals(ComparePane.BYTECODE)) {
            services().commands().run("showBytecode");
        }
    }

    // ------------------------------------------------------------------ the tab

    @Override
    public Object input() {
        return input;
    }

    @Override
    public Glyph glyph() {
        return Glyph.icon("compare", Glyph.Tone.ACTIVE);
    }

    private String simpleName() {
        return entry().name().replaceFirst("\\.class$", "");
    }

    @Override
    public String name() {
        return "Compare: " + simpleName();
    }

    @Override
    public String where() {
        return EntryKey.folder(entry());
    }

    @Override
    public String origin() {
        return entry().archive().name();
    }

    @Override
    public String tip() {
        return "Compare engines: " + EntryKey.of(entry());
    }

    @Override
    public Node node() {
        return node;
    }

    @Override
    public void focus() {
        front().code.requestFocus();
    }

    @Override
    public void closed() {
        panes.forEach(ComparePane::stop);
    }

    @Override
    public void show(Place p) {
        int line = p instanceof Place.Original o ? o.line() : p instanceof Place.Left l && VIEW.equals(l.view()) ? l.line() : 0;
        if (line > 0) {
            wanted = line;
            show(line);
        }
    }

    @Override
    public Place place() {
        int line = wanted > 0 ? wanted : front.original();
        return line == 0 ? Place.START : new Place.Left(VIEW, line, 1, 1, 0);
    }
}
