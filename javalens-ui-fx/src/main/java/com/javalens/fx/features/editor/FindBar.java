package com.javalens.fx.features.editor;

import com.javalens.core.Settings;
import com.javalens.core.TaskScheduler.Priority;
import com.javalens.fx.components.Buttons;
import com.javalens.fx.components.SearchField;
import com.javalens.fx.components.SearchField.Match;
import com.javalens.fx.components.Texts;
import com.javalens.fx.workbench.Subject;
import com.javalens.ui.common.text.TextFinder;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;

import java.util.List;
import java.util.function.BiConsumer;
import java.util.regex.PatternSyntaxException;

/** Find in the open file. It searches while the user types, in the background, and marks every match. */
final class FindBar extends HBox {
    /** What was looked for last, in whichever file. */
    private static String last = "";

    private final Pane pane;
    private final Settings settings;
    private final SearchField field;
    private final Label count = Texts.body("");
    private final TextFinder finder = new TextFinder();
    /** Goes up with every search, so a slow one ends early. */
    private volatile int wanted;
    private boolean filling;

    FindBar(Pane pane) {
        this.pane = pane;
        settings = pane.kit.lens.settings();
        getStyleClass().add("jl-find-bar");
        List<Match> ways = List.of(pane.ways());
        field = new SearchField("Find in this file", pane.findPrompt(), pane.ways());
        way(ways, Match.CASE, settings.findMatchCase, (s, on) -> s.findMatchCase = on);
        way(ways, Match.WORD, settings.findWholeWord, (s, on) -> s.findWholeWord = on);
        way(ways, Match.REGEX, settings.findRegex, (s, on) -> s.findRegex = on);
        Region space = new Region();
        HBox.setHgrow(space, javafx.scene.layout.Priority.ALWAYS);
        count.setMinWidth(USE_PREF_SIZE);
        getChildren().addAll(field, Buttons.icon("arrow-up", "Previous Match", pane.kit.menus().key("findPrev"), () -> step(false)),
                Buttons.icon("arrow-down", "Next Match", pane.kit.menus().key("findNext"), () -> step(true)), count, space,
                Buttons.icon("search", "Search everywhere for this", pane.kit.menus().key("findInFiles"), () -> pane.kit.workbench.run("findInFiles", Subject.text(field.getText()))),
                Buttons.icon("close", "Close", "Esc", pane::closeFind));
        field.textProperty().addListener((o, was, now) -> {
            if (!filling) {
                last = now;
                search(true);
            }
        });
        // Before the field, which would only empty itself on Esc.
        addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == KeyCode.ESCAPE) {
                pane.closeFind();
                e.consume();
            } else if (e.getCode() == KeyCode.ENTER && e.getTarget() == field) {
                step(!e.isShiftDown());
                e.consume();
            }
        });
    }

    private void way(List<Match> ways, Match m, boolean on, BiConsumer<Settings, Boolean> save) {
        if (ways.contains(m)) {
            field.matching(m).set(on);
            field.matching(m).addListener((o, was, now) -> {
                pane.kit.services.preferences().change(s -> save.accept(s, now));
                search(true);
            });
        }
    }

    boolean isOpen() {
        return getParent() != null;
    }

    /** @param selected text to look for, or empty to go on with what was looked for last */
    void open(String selected) {
        finder.startAt(pane.findFrom());
        filling = true;
        field.setText(selected.isEmpty() ? last : selected);
        filling = false;
        last = field.getText();
        field.requestFocus();
        field.selectAll();
        search(true);
    }

    /** The next match is counted from here, because the user went here. */
    void startAt(int offset) {
        if (isOpen()) {
            finder.startAt(offset);
            show(false);
        }
    }

    /** The text is another one now. */
    void again() {
        finder.startAt(pane.findFrom());
        search(false);
    }

    /** What is looked for. */
    String text() {
        return field.getText();
    }

    private boolean is(Match m) {
        return List.of(pane.ways()).contains(m) && field.matching(m).get();
    }

    private void search(boolean jump) {
        int me = ++wanted;
        TextFinder.Query q = new TextFinder.Query(field.getText(), is(Match.CASE), is(Match.WORD), is(Match.REGEX));
        String wrong = null;
        if (q.regex()) {
            try {
                q.pattern();
            } catch (PatternSyntaxException e) {
                wrong = "Not a regular expression: " + e.getDescription();
            }
        }
        field.setInvalid(wrong);
        if (q.text().isEmpty() || wrong != null) {
            finder.clear();
            pane.mark(Pane.NO_MATCHES, -1);
            count.setText(wrong == null ? "" : wrong);
            return;
        }
        pane.kit.later(Priority.SEARCH, () -> pane.search(q, () -> wanted != me), m -> {
            if (wanted == me && m != null && isOpen()) {
                finder.show(m, jump);
                show(jump);
            }
        });
    }

    void step(boolean forward) {
        if (finder.step(forward)) {
            show(true);
        }
    }

    private void show(boolean go) {
        pane.mark(finder.matches(), finder.current());
        count.setText(field.getText().isEmpty() ? "" : finder.summary());
        if (go && finder.current() >= 0) {
            pane.reveal(finder.start(), finder.end());
        }
    }
}
