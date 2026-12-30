package com.javalens.fx.features.search;

import com.javalens.api.vfs.Entry;
import com.javalens.api.vfs.EntryKind;
import com.javalens.core.SourceDocument;
import com.javalens.core.TaskScheduler.Priority;
import com.javalens.fx.components.Buttons;
import com.javalens.fx.components.GlyphView;
import com.javalens.fx.components.Menus;
import com.javalens.fx.components.StateView;
import com.javalens.fx.components.Texts;
import com.javalens.fx.components.code.CodeOptions;
import com.javalens.fx.components.code.CodeView;
import com.javalens.fx.components.code.LineNumbers;
import com.javalens.fx.theme.AppTheme;
import com.javalens.ui.common.editor.EditorPrefs;
import com.javalens.ui.common.editor.Place;
import com.javalens.ui.common.platform.Messages;
import com.javalens.ui.common.search.Found;
import com.javalens.ui.common.search.ResultPlaces;
import com.javalens.ui.common.text.CodeDocument;
import com.javalens.ui.common.text.FileText;
import com.javalens.ui.common.text.Language;
import com.javalens.ui.common.text.LineIndex;
import com.javalens.ui.common.text.TextFinder;
import javafx.animation.PauseTransition;
import javafx.scene.control.Label;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.util.Duration;

import java.io.FileNotFoundException;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** The code around the selected result. It is read when the selection rests, not for every row the arrow keys pass. */
final class Preview extends BorderPane {
    private static final int REST_MS = 120;
    /** Of a longer match, the start is what has to be seen. */
    private static final int LONG = 40;
    private static final TextFinder.Matches NO_MATCHES = new TextFinder.Matches(new int[0], new int[0], false);

    /** A file that was read. The next result is often in the same one. */
    private record File(Entry entry, SourceDocument source, CodeDocument text) {
    }

    /** @param line from 1 */
    private record Shown(File file, int line, TextFinder.Matches matches) {
    }

    private final Desk desk;
    private final CodeView code = new CodeView(AppTheme.codeColors(AppTheme.palette()));
    private final StateView state = new StateView(code);
    private final GlyphView glyph = new GlyphView();
    private final Label name = Texts.strong("");
    private final Label where = Texts.caption("");
    private final HBox head;
    private final PauseTransition rest = new PauseTransition(Duration.millis(REST_MS));
    private volatile File last;
    private volatile int asked;

    /** @param open opens the result that is shown */
    Preview(Desk desk, Runnable open) {
        this.desk = desk;
        Region space = new Region();
        HBox.setHgrow(space, javafx.scene.layout.Priority.ALWAYS);
        name.setMinWidth(40);
        where.setMinWidth(0);
        head = new HBox(glyph, name, where, space, Buttons.icon("open", "Open in the editor", "Enter", open));
        head.getStyleClass().add("jl-preview-head");
        setTop(head);
        setCenter(state);
        setMinSize(0, 0);
        code.setAccessibleText("Code of the selected result");
        code.setMenu(() -> List.of(Menus.item("open", "Open", null, open), Menus.line(),
                Menus.item("copy", "Copy", "Ctrl+C", code::copy), Menus.item(null, "Select All", "Ctrl+A", code::selectAll)));
        AppTheme.follow(this, Preview::look);
        look();
        clear();
    }

    private void look() {
        EditorPrefs p = EditorPrefs.of(desk.settings);
        code.setColors(AppTheme.codeColors(AppTheme.palette()));
        code.setOptions(new CodeOptions(LineNumbers.valueOf(p.lineNumbers().toUpperCase(Locale.ROOT)), false, p.indentGuides(), false, 0, false, 0));
        code.setFontSize(desk.settings.editorFontSize);
    }

    /** Nothing is selected. */
    void clear() {
        rest.stop();
        asked++;
        head(false);
        state.showEmpty("code", "Select a result to see its code here.", null, null);
    }

    private void head(boolean on) {
        head.setVisible(on);
        head.setManaged(on);
    }

    /** @param marks what was looked for, to mark it; may be null */
    void show(Found f, Pattern marks, boolean ownPattern) {
        int me = ++asked;
        rest.setOnFinished(e -> load(f, marks, ownPattern, me));
        rest.playFromStart();
    }

    private void load(Found f, Pattern marks, boolean ownPattern, int me) {
        glyph.show(ResultRows.file(f));
        name.setText(ResultRows.fileName(f));
        where.setText(ResultRows.folder(f));
        head(true);
        if (last == null || !last.entry().equals(f.entry().orElse(null))) {
            state.showLoading("Reading " + ResultRows.fileName(f) + "…", null);
        }
        desk.services.later(Priority.SEARCH, () -> read(f, marks, ownPattern, me), s -> {
            if (me == asked && s != null) {
                show(s);
            }
        }, error -> {
            if (me == asked) {
                state.showError("Can't show " + ResultRows.fileName(f) + ": " + Messages.reason(error), () -> load(f, marks, ownPattern, me));
            }
        });
    }

    private Shown read(Found f, Pattern marks, boolean ownPattern, int me) throws Exception {
        if (me != asked) {
            return null;
        }
        Entry e = f.entry().orElseThrow(() -> new FileNotFoundException("its archive was closed"));
        e = f.outer() == null ? e : desk.lens.sources().outerEntry(e);
        File file = last;
        if (file == null || !file.entry().equals(e)) {
            file = read(e);
            last = file;
        }
        f.findSource(desk.lens.usages());
        int line = 1;
        if (file.source() != null) {
            line = ResultPlaces.lineIn(file.source(), f, marks);
        } else if (ResultPlaces.of(f, marks) instanceof Place.Text t) {
            line = t.find(file.text().lines().lines(), file.text().lines()::line);
        }
        TextFinder.Matches m = marks == null ? NO_MATCHES : TextFinder.find(file.text().text(), marks, ownPattern, () -> me != asked);
        return m == null ? null : new Shown(file, line, m);
    }

    private File read(Entry e) throws Exception {
        if (e.kind() == EntryKind.CLASS) {
            SourceDocument d = desk.lens.sources().decompile(e, desk.settings.engine);
            return new File(e, d, CodeDocument.of(d.java() ? Language.JAVA : Language.BYTECODE, d.text(), d.lineMap().toArray()));
        }
        byte[] bytes = e.open().readAll();
        if (FileText.isBinary(bytes)) {
            throw new IllegalArgumentException("it is not a text");
        }
        return new File(e, null, CodeDocument.of(Language.of(e.path()), FileText.of(bytes), new int[0]));
    }

    private void show(Shown s) {
        look();
        if (code.document() != s.file().text()) {
            code.setDocument(s.file().text());
        }
        LineIndex li = s.file().text().lines();
        int line = Math.max(0, Math.min(li.lines(), s.line()) - 1);
        int current = -1;
        for (int i = 0; i < s.matches().size() && current < 0; i++) {
            current = s.matches().starts()[i] >= li.start(line) && s.matches().starts()[i] <= li.end(line) ? i : -1;
        }
        code.setMatches(s.matches(), current);
        int end = current < 0 ? 0 : Math.min(s.matches().ends()[current], s.matches().starts()[current] + LONG) - li.start(line);
        code.goTo(line, end, true); // so far to the right that the match can be seen
        state.showContent();
    }

    /** Reads the file again: another engine is chosen, or its archive was closed. */
    void forget() {
        last = null;
    }
}
