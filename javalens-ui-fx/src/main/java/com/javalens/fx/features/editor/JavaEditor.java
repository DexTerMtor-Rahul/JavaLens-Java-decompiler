package com.javalens.fx.features.editor;

import com.javalens.api.vfs.Entry;
import com.javalens.core.SourceDocument;
import com.javalens.fx.components.Chooser;
import com.javalens.fx.components.Crumbs;
import com.javalens.fx.components.RowContent;
import com.javalens.fx.workbench.ClassEditor;
import com.javalens.core.nav.Target;
import com.javalens.index.Sym;
import com.javalens.ui.common.editor.Members;
import com.javalens.ui.common.editor.Place;
import com.javalens.ui.common.editor.Symbols;
import com.javalens.ui.common.icons.Glyph;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** A file with Java code: a class, or a source file. */
abstract class JavaEditor extends FileEditor implements ClassEditor {
    JavaEditor(Kit kit, Entry entry) {
        super(kit, entry);
    }

    /** The Java code, or null while it isn't known what the file is. */
    final JavaPane source() {
        return has(View.SOURCE) ? (JavaPane) pane(View.SOURCE) : null;
    }

    @Override
    public final SourceDocument document() {
        JavaPane p = source();
        return p == null ? null : p.document();
    }

    @Override
    public final Members members() {
        JavaPane p = source();
        return p == null ? Members.NONE : p.members();
    }

    @Override
    public final int line() {
        JavaPane p = source();
        if (p == null || !p.isReady()) {
            return 1;
        }
        return pane() instanceof BytecodePane b && b.isReady() ? line(b, p) : p.line();
    }

    /** In the bytecode it is the line the instruction was made from, or else the line of the member around it. */
    private int line(BytecodePane b, JavaPane source) {
        int original = b.originalLine();
        int line = original > 0 ? source.lineOf(original) : 0;
        List<Members.Line> all = members().lines();
        if (line > 0 || all.isEmpty()) {
            return line > 0 ? line : source.line();
        }
        Members.Line around = b.around(all);
        return around != null ? around.line() : all.stream().mapToInt(Members.Line::line).min().getAsInt();
    }

    @Override
    public final Sym symbol() {
        return pane() instanceof JavaPane p ? p.symbol() : pane() instanceof BytecodePane b ? b.symbol() : null;
    }

    private Members.Line member() {
        return view() == View.HEX ? null : members().at(line());
    }

    @Override
    final List<Crumbs.Crumb> inside() {
        Members.Line m = member();
        if (m == null) {
            return List.of();
        }
        List<Crumbs.Crumb> all = new ArrayList<>();
        Sym s = m.sym();
        Sym type = s.kind().isType() ? s : s.enclosingType();
        if (type != null && type.name().contains(".")) {
            all.add(new Crumbs.Crumb(type.name().substring(type.name().indexOf('.') + 1), Glyph.of(type.kind(), type.flags()), this::chooseMember));
        }
        if (!s.kind().isType()) {
            all.add(new Crumbs.Crumb(Symbols.shortName(s), Glyph.of(s.kind(), s.flags()), this::chooseMember));
        }
        return all;
    }

    @Override
    final void nameClicked() {
        chooseMember();
    }

    /** Why {@link #chooseMember} can't run now, or null. */
    final String cannotChooseMember() {
        return !members().lines().isEmpty() ? null : document() == null ? noCode() : "The members are not indexed yet";
    }

    /** Why there is no code. */
    final String noCode() {
        return isUnreadable() ? "The class can't be read" : "The class is still being decompiled";
    }

    /** File Structure: the members in a list that filters while typing. */
    final void chooseMember() {
        List<Members.Line> all = members().lines();
        String reason = cannotChooseMember();
        if (reason != null) {
            kit.hint(reason);
            return;
        }
        String title = "Members of " + name();
        Chooser<Members.Line> box = new Chooser<>(title, title, text -> all.stream()
                .filter(l -> Symbols.signature(l.sym()).toLowerCase(Locale.ROOT).contains(text.strip().toLowerCase(Locale.ROOT))).toList(),
                l -> RowContent.of(Glyph.of(l.sym().kind(), l.sym().flags()), Symbols.signature(l.sym())).detail("line " + l.line()),
                "No member has this name", l -> {
            kit.editors().jump(() -> show(new Place.Declaration(Target.of(l.sym()))));
            focus();
            return true;
        }, null);
        Members.Line here = member();
        if (here != null) {
            box.startAt(here);
        }
        box.show(kit.workbench.stage());
    }

    /** {@code com.acme.Order#total}, or with the line when the caret is on no name. */
    final String reference(boolean member) {
        Sym s = symbol();
        if (s != null) {
            return member ? Symbols.reference(s) : Symbols.qualified(s);
        }
        SourceDocument d = document();
        String type = d == null ? name() : d.internalName().replace('/', '.');
        int original = member && pane() != null ? pane().originalLine() : 0;
        return member ? type + ":" + (original > 0 ? original : line()) : type;
    }
}
