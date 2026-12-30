package com.javalens.fx.features.editor;

import com.javalens.core.TaskScheduler.Priority;
import com.javalens.fx.components.Menus;
import com.javalens.fx.components.Prompt;
import com.javalens.fx.components.SearchField;
import com.javalens.fx.components.Texts;
import com.javalens.fx.components.code.CodeView;
import com.javalens.fx.components.code.LineNumbers;
import com.javalens.fx.theme.AppTheme;
import com.javalens.fx.workbench.EditorArea.How;
import com.javalens.fx.workbench.Subject;
import com.javalens.index.Sym;
import com.javalens.ui.common.editor.Place;
import com.javalens.ui.common.platform.Keybindings;
import com.javalens.ui.common.text.CodeDocument;
import com.javalens.ui.common.text.LineIndex;
import com.javalens.ui.common.text.Language;
import com.javalens.ui.common.text.TextFinder;
import com.javalens.ui.common.text.TextTools;
import javafx.scene.control.MenuItem;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.function.BooleanSupplier;

/** Text of any kind: code, configuration, logs. What a name in it leads to is up to those that extend it. */
class TextPane extends Pane {
    /** Bookmarks belong to the lines of the source, so only its view shows and sets them. */
    static final String NO_BOOKMARK = "Bookmarks belong to source lines. Switch to Source first";

    final CodeView code;
    private final QuickInfo info;
    private Language language = Language.PLAIN;
    /** The caret is moved by a search and not by the user. */
    private boolean searching;
    private int hovered;
    private int asked;

    TextPane(FileEditor editor, View view) {
        this(editor, view, new CodeView(AppTheme.codeColors(AppTheme.palette())));
    }

    private TextPane(FileEditor editor, View view, CodeView code) {
        super(editor, view, code);
        this.code = code;
        code.setAccessibleText(editor.entry.name());
        info = new QuickInfo(kit, code, this::infoAt);
        code.setOnRest(info::rest);
        code.setOnAway(info::away);
        code.setOnCaret(() -> {
            if (isReady()) {
                if (!searching) {
                    movedByHand();
                }
                kit.editors().caretMoved(editor);
            }
        });
        code.setOnZoomStep(this::zoom);
        code.setOnNumbers(kit.look::nextNumbers);
        code.setOnLinkHover(this::hover);
        code.setOnLink(at -> follow(at, How.KEEP));
        code.setMenu(this::menu);
        code.setGutterMenu(this::gutterMenu);
        if (hasBookmarks()) {
            code.setOnBookmark(this::toggleBookmark);
        }
        look();
    }

    // ------------------------------------------------------------------ the text

    /** The text as it can be shown at once; {@link #setText} adds the rest. For the background. */
    static CodeDocument firstLook(Language l, String text, int[] originalLines) {
        return l == Language.JAVA && CodeDocument.needsPreview(text) ? CodeDocument.javaPreview(text, originalLines) : CodeDocument.of(l, text, originalLines);
    }

    /** Shows a text. What was collapsed in the text before is collapsed in this one too. */
    final void setText(CodeDocument d, Language l) {
        CodeDocument before = isReady() || !code.document().text().isEmpty() ? code.document() : null;
        BitSet closed = code.closedFolds();
        language = l;
        unready(); // the caret jumps to the start; nobody has to know
        code.setDocument(d);
        refreshBookmarks();
        if (l == Language.JAVA && CodeDocument.needsPreview(d.text())) {
            // A very long class: its first screens show at once, the rest gets its colours and folds now.
            kit.later(Priority.DECOMPILE, () -> CodeDocument.java(d.text(), d.originalLines()), full -> {
                if (code.document() == d) {
                    code.refine(full);
                    fold(before, closed, full);
                }
            });
        } else {
            fold(before, closed, d);
        }
        ready();
    }

    private void fold(CodeDocument before, BitSet closed, CodeDocument now) {
        if (before != null) {
            code.setClosedFolds(TextTools.carry(before, closed, now));
        } else if (kit.look.prefs().foldImports()) {
            code.foldImports();
        }
    }

    final String text() {
        return code.document().text();
    }

    /** The selected words and the name at the caret. */
    @Override
    Subject subjectOf(String selected) {
        int at = offset();
        int[] word = TextTools.wordAt(text(), at);
        String name = word == null ? null : text().substring(word[0], word[1]);
        return new Subject(symbolAt(at), selected.isBlank() ? null : selected, name, null, () -> code.boundsOf(at));
    }

    /** Finds the class, method or field at an offset, or null when there can't be one. */
    Callable<Sym> symbolAt(int offset) {
        return null;
    }

    /** The selected name, or the one at the caret, counts from its first letter. */
    final int offset() {
        return code.hasSelection() ? code.selectionStart() : code.caret();
    }

    /** Line of the caret, from 1. */
    final int line() {
        return code.caretLine() + 1;
    }

    @Override
    void look() {
        code.setColors(AppTheme.codeColors(AppTheme.palette()));
        code.setOptions(kit.look.options());
        if (code.fontSize() != kit.look.fontSize()) {
            code.setFontSize(kit.look.fontSize());
        }
    }

    @Override
    void closed() {
        super.closed();
        info.hide();
    }

    // ------------------------------------------------------------------ places

    @Override
    Place.Left here() {
        CodeView.Scroll s = code.scroll();
        return new Place.Left(view.name(), line(), column(), s.line() + 1, s.within());
    }

    private int column() {
        return code.caret() - code.document().lines().start(code.caretLine()) + 1;
    }

    @Override
    void arrive(Place p) {
        if (p instanceof Place.Left l) {
            code.goTo(l.line() - 1, l.column() - 1, false);
            code.scrollTo(new CodeView.Scroll(Math.max(0, Math.min(code.document().lines().lines(), l.top()) - 1), l.within()));
        } else if (p instanceof Place.Line l) {
            code.goTo(l.line() - 1, l.column() - 1, true);
        } else if (p instanceof Place.Original o) {
            int line = lineOf(o.line());
            if (line > 0 && o.name() != null) {
                selectName(line, o.name());
            } else if (line > 0) {
                code.goTo(line - 1, 0, true);
            }
        } else if (p instanceof Place.Text t) {
            LineIndex li = code.document().lines();
            int line = t.find(li.lines(), li::line) - 1;
            code.goTo(line, 0, true);
            int at = li.line(line).indexOf(t.text());
            if (at >= 0 && t.to() > t.from()) {
                code.select(li.start(line) + at + t.from(), li.start(line) + at + t.to());
            }
        }
    }

    /** The line here for a line of the original source, or 0. In a text that was not decompiled they are the same. */
    int lineOf(int original) {
        return original;
    }

    /** Selects a name, or a text in quotes, on a line; goes to the line when it isn't there. */
    final void selectName(int line, String name) {
        LineIndex li = code.document().lines();
        int start = li.start(line - 1);
        String text = li.line(line - 1);
        for (int at = text.indexOf(name); at >= 0; at = text.indexOf(name, at + 1)) {
            int[] word = TextTools.wordAt(text, at);
            if (name.startsWith("\"") || word != null && word[0] == at && word[1] == at + name.length()) {
                code.goTo(line - 1, 0, true); // the upper third, also when it is on the screen already
                code.select(start + at, start + at + name.length());
                return;
            }
        }
        code.goTo(line - 1, 0, true);
    }

    @Override
    String position() {
        int selected = code.selectionEnd() - code.selectionStart();
        return "Ln " + line() + ":" + column() + (selected > 0 ? "  (" + Texts.count(selected) + " selected)" : "");
    }

    /** "42" or "42:7": every number that is typed shows its line at once; giving up returns to where the user was. */
    @Override
    void askWhere() {
        int lines = code.document().lines().lines();
        Place before = here();
        int from = code.selectionStart();
        int to = code.selectionEnd();
        new Prompt("Go to Line", line() + ":" + column(), typed -> {
            int[] at = lineAndColumn(typed);
            if (at == null || at[0] < 1 || at[0] > lines) {
                return new Prompt.Reply("Type a line from 1 to " + Texts.count(lines) + ", with a column if you like: 42:7", false);
            }
            code.goTo(at[0] - 1, at[1] - 1, true);
            return new Prompt.Reply("Line " + Texts.count(at[0]) + " of " + Texts.count(lines) + (at[1] > 1 ? ", column " + at[1] : ""), true);
        }, typed -> {
            int[] at = lineAndColumn(typed);
            arrive(before); // so that Back returns there
            kit.editors().jump(() -> code.goTo(at[0] - 1, at[1] - 1, true));
            focus();
        }, () -> {
            code.select(from, to);
            arrive(before);
            if (from != to) {
                CodeView.Scroll s = code.scroll();
                code.select(from, to);
                code.scrollTo(s);
            }
            focus();
        }).show(this);
    }

    /** Line and column, both from 1, or null. */
    static int[] lineAndColumn(String typed) {
        String[] parts = typed.strip().split("[:,\\s]+");
        try {
            int line = Integer.parseInt(parts[0]);
            return new int[]{line, parts.length > 1 ? Math.max(1, Integer.parseInt(parts[1])) : 1};
        } catch (NumberFormatException e) {
            return null;
        }
    }

    // ------------------------------------------------------------------ searching

    @Override
    SearchField.Match[] ways() {
        return new SearchField.Match[]{SearchField.Match.CASE, SearchField.Match.WORD, SearchField.Match.REGEX};
    }

    @Override
    String findPrompt() {
        return "Find in " + editor.name();
    }

    @Override
    String selectedForFind() {
        String s = code.selectedText();
        return s.indexOf('\n') >= 0 ? "" : s;
    }

    @Override
    int findFrom() {
        return code.selectionStart();
    }

    @Override
    TextFinder.Matches search(TextFinder.Query q, BooleanSupplier stop) {
        return TextFinder.find(text(), q, stop);
    }

    @Override
    void mark(TextFinder.Matches m, int current) {
        code.setMatches(m, current);
    }

    @Override
    void reveal(int from, int to) {
        searching = true;
        code.select(from, to);
        searching = false;
    }

    // ------------------------------------------------------------------ links and quick info

    /** Range of the name at an offset when it leads somewhere, otherwise null. In the background. */
    int[] linkAt(int offset) {
        return null;
    }

    /** What is known about the place at an offset, or null. In the background. */
    QuickInfo.Card infoAt(int offset) {
        return null;
    }

    /** Goes where the name at an offset leads. Says so when that is nowhere. */
    void follow(int offset, How how) {
        kit.hint("There is no link here");
    }

    private void hover(int offset) {
        int me = ++hovered;
        if (offset >= 0) {
            kit.later(Priority.NAVIGATE, () -> linkAt(offset), link -> {
                if (me == hovered && link != null) {
                    code.setLink(link[0], link[1]);
                }
            }, error -> { });
        }
    }

    final void showInfo() {
        info.show(offset());
    }

    /** Finds something for the last click; the answer to an earlier one is dropped. */
    final <T> void find(Callable<T> work, java.util.function.Consumer<T> then) {
        int me = ++asked;
        kit.later(Priority.NAVIGATE, work, r -> {
            if (me == asked) {
                then.accept(r);
            }
        });
    }

    // ------------------------------------------------------------------ bookmarks

    boolean hasBookmarks() {
        return view != View.BYTECODE;
    }

    /** @param line from 0 */
    final void toggleBookmark(int line) {
        String text = code.document().lines().line(line);
        boolean added = kit.services.bookmarks().toggle(editor.key(), editor.name(), line + 1, text);
        kit.hint((added ? "Bookmark added: " : "Bookmark removed: ") + editor.name() + ":" + (line + 1));
    }

    final void refreshBookmarks() {
        BitSet lines = new BitSet();
        if (hasBookmarks()) {
            kit.services.bookmarks().lines(editor.key()).forEach(l -> lines.set(l - 1));
        }
        code.setBookmarks(lines);
    }

    // ------------------------------------------------------------------ menus

    /** Commands that lead away from here. */
    List<MenuItem> places() {
        return kit.menus().items("declaration");
    }

    /** Always in the same order: go to, find, copy, view. */
    private List<MenuItem> menu() {
        List<MenuItem> m = new ArrayList<>(places());
        m.addAll(kit.menus().items(null, "find", "findInFiles", "searchPool"));
        m.add(quickSearch());
        m.addAll(kit.menus().items(null, "copy"));
        m.add(Menus.item(null, "Copy Line", null, () -> kit.copy(code.document().lines().line(code.caretLine()).strip())));
        m.addAll(kit.menus().items("copyReference", "copyQualifiedName", "selectAll", null, "bookmark", "selectInProject"));
        m.addAll(editor.viewItems());
        return m;
    }

    /** By its key, quick search goes on with the text of last time; from here it takes the word that was clicked. */
    private MenuItem quickSearch() {
        String word = kit.workbench.subject().wanted();
        if (word == null || word.isBlank() || word.indexOf('\n') >= 0) {
            return kit.menus().item(Keybindings.QUICK_SEARCH);
        }
        String shown = word.length() > 40 ? word.substring(0, 39) + "…" : word;
        return Menus.item("search", "Quick Search for “" + shown + "”", kit.menus().key(Keybindings.QUICK_SEARCH), () -> kit.workbench.run(Keybindings.QUICK_SEARCH, Subject.text(word)));
    }

    private List<MenuItem> gutterMenu() {
        List<MenuItem> m = new ArrayList<>();
        if (code.document().originalLines().length > 0) {
            m.add(Menus.section("Line numbers"));
            LineNumbers now = code.options().numbers();
            m.add(Menus.choice("Both", now == LineNumbers.BOTH, () -> kit.look.setNumbers("both")));
            m.add(Menus.choice("Decompiled", now == LineNumbers.DECOMPILED, () -> kit.look.setNumbers("decompiled")));
            m.add(Menus.choice("Original, as in Stack Traces", now == LineNumbers.ORIGINAL, () -> kit.look.setNumbers("original")));
            m.add(Menus.line());
        }
        m.addAll(kit.menus().items("foldAll", "unfoldAll"));
        return m;
    }

    final Language language() {
        return language;
    }
}
