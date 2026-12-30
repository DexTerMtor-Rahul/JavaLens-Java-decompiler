package com.javalens.fx.features.editor;

import com.javalens.core.SourceDocument;
import com.javalens.core.TaskScheduler.Priority;
import com.javalens.core.nav.Target;
import com.javalens.fx.components.Buttons;
import com.javalens.fx.workbench.EditorArea.How;
import com.javalens.index.Sym;
import com.javalens.ui.common.editor.Frames;
import com.javalens.ui.common.editor.Members;
import com.javalens.ui.common.editor.Place;
import com.javalens.ui.common.editor.Symbols;
import com.javalens.ui.common.platform.Messages;
import com.javalens.ui.common.text.CodeDocument;
import com.javalens.ui.common.text.Language;
import com.javalens.ui.common.text.LineIndex;
import javafx.scene.control.MenuItem;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;

/** The instructions of a class. They lead to what they call, and tell what is on the stack before them. */
final class BytecodePane extends TextPane {
    private record Loaded(SourceDocument doc, CodeDocument text, byte[] bytes) {
    }

    private volatile Loaded loaded;

    BytecodePane(FileEditor editor) {
        super(editor, View.BYTECODE);
        load();
    }

    private void load() {
        state.showLoading("Disassembling " + editor.entry.name() + "…", null);
        kit.later(Priority.DECOMPILE, () -> {
            SourceDocument d = kit.lens.sources().decompileWith(editor.entry, "bytecode");
            return new Loaded(d, firstLook(Language.BYTECODE, d.text(), d.lineMap().toArray()), editor.entry.open().readAll());
        }, l -> {
            loaded = l;
            setText(l.text(), Language.BYTECODE);
        }, error -> state.showError("This class can't be disassembled: " + Messages.reason(error), List.of(), this::load,
                List.of(Buttons.normal("Show bytes", () -> editor.switchTo(View.HEX)))));
    }

    @Override
    int originalLine() {
        return loaded == null || loaded.doc().lineMap().isEmpty() ? 0 : loaded.doc().lineMap().originalLineOf(line());
    }

    @Override
    int lineOf(int original) {
        return loaded.doc().lineMap().outputLineOf(original);
    }

    @Override
    void arrive(Place p) {
        super.arrive(p instanceof Place.Declaration d ? new Place.Line(declaration(d.target())) : p);
    }

    /** Line of "public placeOrder(Lcom/acme/OrderRequest;)V" or "private I total"; 1 when there is none. */
    private int declaration(Target t) {
        if (t.memberName() == null) {
            return 1;
        }
        String what = head(t);
        LineIndex li = code.document().lines();
        for (int at = text().indexOf(what); at >= 0; at = text().indexOf(what, at + 1)) {
            int line = li.lineOf(at);
            String l = li.line(line);
            if (isHead(l) && declares(l, t)) {
                return line + 1;
            }
        }
        return 1;
    }

    /** Of the members of the class, the one that the caret is in; null when it is above the first. */
    Members.Line around(List<Members.Line> members) {
        LineIndex li = code.document().lines();
        for (int i = code.caretLine(); i >= 0; i--) {
            String l = li.line(i);
            if (isHead(l)) {
                return members.stream().filter(m -> !m.sym().kind().isType() && declares(l, Target.of(m.sym()))).findFirst().orElse(null);
            }
        }
        return null;
    }

    /** Members stand two spaces from the edge, instructions and comments on them don't. */
    private static boolean isHead(String line) {
        return line.length() > 2 && line.startsWith("  ") && Character.isLetter(line.charAt(2));
    }

    private static boolean declares(String head, Target t) {
        String what = head(t);
        return isMethod(t) ? head.contains(what) : head.endsWith(what) || head.contains(what + " = ");
    }

    private static String head(Target t) {
        return " " + t.memberName() + (isMethod(t) ? t.memberDesc() : "");
    }

    private static boolean isMethod(Target t) {
        return t.memberDesc() != null && t.memberDesc().startsWith("(");
    }

    // ------------------------------------------------------------------ instructions

    private int lineAt(int offset) {
        return code.document().lines().lineOf(offset);
    }

    private Optional<Sym> named(int line) {
        return Symbols.inInstruction(kit.lens.workspace().index(), code.document().lines().line(line));
    }

    /** The class, method or field the instruction at the caret names, or null. */
    Sym symbol() {
        return isReady() ? named(code.caretLine()).orElse(null) : null;
    }

    @Override
    Callable<Sym> symbolAt(int offset) {
        int line = lineAt(offset);
        return () -> named(line).orElse(null);
    }

    @Override
    int[] linkAt(int offset) {
        LineIndex li = code.document().lines();
        int line = lineAt(offset);
        String text = li.line(line);
        // The instruction itself is no link, only what follows it.
        int start = text.length() - text.stripLeading().length();
        int operand = text.indexOf(' ', start) + 1;
        return operand > 0 && offset >= li.start(line) + operand && named(line).isPresent()
                ? new int[]{li.start(line) + operand, li.start(line) + text.stripTrailing().length()} : null;
    }

    @Override
    void follow(int offset, How how) {
        int line = lineAt(offset);
        find(() -> named(line), s -> {
            if (s.isEmpty()) {
                kit.hint("This line names no class, method or field of the open archives");
            } else {
                kit.workbench.navigator().open(s.get(), how);
            }
        });
    }

    @Override
    QuickInfo.Card infoAt(int offset) {
        Loaded l = loaded;
        LineIndex li = l.text().lines();
        int line = li.lineOf(offset);
        String text = li.line(line);
        if (!text.startsWith("    ") || text.isBlank()) {
            return null;
        }
        Frames.FrameInfo f = Frames.frameAt(l.text().text(), l.bytes(), li.start(line), text.strip());
        return f == null ? null : new QuickInfo.Card(li.start(line) + 4, li.end(line), f.insn(), List.of("Locals: " + f.locals(), "Stack: " + f.stack()));
    }

    @Override
    List<MenuItem> places() {
        return kit.menus().items("declaration", "usages", "quickInfo");
    }
}
