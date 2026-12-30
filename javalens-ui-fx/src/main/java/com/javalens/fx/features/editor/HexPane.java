package com.javalens.fx.features.editor;

import com.javalens.core.TaskScheduler.Priority;
import com.javalens.fx.components.Menus;
import com.javalens.fx.components.Prompt;
import com.javalens.fx.components.SearchField;
import com.javalens.fx.components.Texts;
import com.javalens.fx.components.code.HexView;
import com.javalens.fx.theme.AppTheme;
import com.javalens.ui.common.editor.Place;
import com.javalens.ui.common.platform.Messages;
import com.javalens.ui.common.text.HexText;
import com.javalens.ui.common.text.TextFinder;
import javafx.scene.control.MenuItem;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

/** The bytes of a file. */
final class HexPane extends Pane {
    /** More text than this in the clipboard brings other programs down. */
    private static final int COPIED = 1 << 20;
    private static final int SEARCHED = 64;

    private final HexView hex;
    private boolean searching;

    /** @param bytes null when they have to be read */
    HexPane(FileEditor editor, byte[] bytes) {
        this(editor, bytes, new HexView(AppTheme.codeColors(AppTheme.palette())));
    }

    private HexPane(FileEditor editor, byte[] bytes, HexView hex) {
        super(editor, View.HEX, hex);
        this.hex = hex;
        hex.setAccessibleText("Bytes of " + editor.entry.name());
        hex.setOnCaret(() -> {
            if (isReady()) {
                if (!searching) {
                    movedByHand();
                }
                kit.editors().caretMoved(editor);
            }
        });
        hex.setOnZoomStep(this::zoom);
        hex.setMenu(this::menu);
        look();
        if (bytes != null) {
            hex.setData(bytes);
            ready();
        } else {
            load();
        }
    }

    private void load() {
        state.showLoading("Reading " + editor.entry.name() + "…", null);
        editor.later(Priority.DECOMPILE, () -> editor.entry.open().readAll(), b -> {
            hex.setData(b);
            ready();
        }, error -> state.showError("This file can't be read: " + Messages.reason(error), this::load));
    }

    @Override
    void look() {
        hex.setColors(AppTheme.codeColors(AppTheme.palette()));
        hex.setFontSize(kit.look.fontSize());
    }

    // ------------------------------------------------------------------ places

    @Override
    Place.Left here() {
        return new Place.Left(view.name(), hex.caret() + 1, 1, hex.topRow() + 1, 0);
    }

    @Override
    void arrive(Place p) {
        if (p instanceof Place.Left l) {
            hex.select(l.line() - 1, l.line());
            hex.setTopRow(l.top() - 1);
        }
    }

    @Override
    String position() {
        int n = hex.data().length;
        int selected = hex.selectionEnd() - hex.selectionStart();
        return n == 0 ? "Empty file" : "Byte 0x" + Integer.toHexString(hex.caret()).toUpperCase() + " of " + Texts.count(n)
                + (selected > 1 ? "  (" + Texts.count(selected) + " selected)" : "");
    }

    @Override
    String cannotAskWhere() {
        return isReady() && hex.data().length == 0 ? "The file is empty" : super.cannotAskWhere();
    }

    @Override
    void askWhere() {
        int n = hex.data().length;
        Place.Left before = here();
        int from = hex.selectionStart();
        int to = hex.selectionEnd();
        new Prompt("Go to Offset", Integer.toHexString(hex.caret()).toUpperCase(), typed -> {
            int at = HexText.parseOffset(typed, n);
            if (at < 0) {
                return new Prompt.Reply("Type an offset up to " + Integer.toHexString(n - 1).toUpperCase() + ", or a decimal one as #" + (n - 1), false);
            }
            hex.select(at, at + 1);
            return new Prompt.Reply("Byte " + Texts.count(at + 1) + " of " + Texts.count(n), true);
        }, typed -> {
            int at = HexText.parseOffset(typed, n);
            arrive(before); // so that Back returns there
            kit.editors().jump(() -> hex.select(at, at + 1));
            focus();
        }, () -> {
            hex.select(from, to);
            hex.setTopRow(before.top() - 1);
            focus();
        }).show(this);
    }

    // ------------------------------------------------------------------ searching

    @Override
    SearchField.Match[] ways() {
        return new SearchField.Match[]{SearchField.Match.CASE};
    }

    @Override
    String findPrompt() {
        return "Text, or bytes such as CA FE";
    }

    @Override
    String selectedForFind() {
        int n = hex.selectionEnd() - hex.selectionStart();
        return n < 2 || n > SEARCHED ? "" : HexText.copy(hex.data(), hex.selectionStart(), hex.selectionEnd()).replace('\n', ' ');
    }

    @Override
    int findFrom() {
        return hex.selectionStart();
    }

    @Override
    TextFinder.Matches search(TextFinder.Query q, BooleanSupplier stop) {
        return HexText.find(hex.data(), HexText.parse(q.text()), q.matchCase());
    }

    @Override
    void mark(TextFinder.Matches m, int current) {
        hex.setMatches(m, current);
    }

    @Override
    void reveal(int from, int to) {
        searching = true;
        hex.select(from, to);
        searching = false;
    }

    // ------------------------------------------------------------------ menu

    private List<MenuItem> menu() {
        int n = hex.data().length;
        List<MenuItem> m = new ArrayList<>();
        m.add(Menus.unavailable(Menus.item(null, "Go to Offset…", kit.menus().key("gotoLine"), this::askWhere), cannotAskWhere()));
        m.addAll(kit.menus().items(null, "find", null, "copy"));
        m.add(Menus.unavailable(Menus.item(null, "Copy All as Hex", null, () -> {
            com.javalens.fx.components.Rows.copy(HexText.copy(hex.data(), 0, n));
            kit.hint("Copied " + Texts.count(n, "byte", "bytes") + " as hex");
        }), n == 0 ? "The file is empty" : n > COPIED ? "Too large to copy (over 1 MB)" : null));
        m.add(Menus.item(null, "Copy Size (" + Texts.count(n, "byte", "bytes") + ")", null, () -> kit.copy(Integer.toString(n))));
        m.addAll(kit.menus().items("selectAll", null, "selectInProject"));
        m.addAll(editor.viewItems());
        return m;
    }
}
