package com.javalens.fx.features.editor;

import com.javalens.core.SourceDocument;
import com.javalens.core.TaskScheduler.Priority;
import com.javalens.core.nav.DeclarationFinder;
import com.javalens.core.nav.JavaText;
import com.javalens.core.nav.SymbolResolver;
import com.javalens.core.nav.Target;
import com.javalens.fx.components.Texts;
import com.javalens.fx.components.code.CodeView;
import com.javalens.fx.workbench.EditorArea.How;
import com.javalens.fx.workbench.Subject;
import com.javalens.index.Sym;
import com.javalens.index.WorkspaceIndex;
import com.javalens.ui.common.editor.Members;
import com.javalens.ui.common.editor.Place;
import com.javalens.ui.common.editor.Symbols;
import com.javalens.ui.common.editor.UsageHints;
import com.javalens.ui.common.platform.Messages;
import com.javalens.ui.common.text.CodeDocument;
import com.javalens.ui.common.text.Language;
import javafx.scene.control.MenuItem;

import java.util.List;
import java.util.concurrent.Callable;

/** Java code: a decompiled class or a source file. Every name in it leads to its declaration. */
final class JavaPane extends TextPane {
    private volatile SourceDocument doc;
    private volatile Members members = Members.NONE;

    /** What stands over the methods, in the order of the view. */
    private List<UsageHints.Hint> hints = List.of();
    private volatile int counted;

    JavaPane(FileEditor editor) {
        super(editor, View.SOURCE);
        code.setOnHint((i, ctrl) -> {
            UsageHints.Hint h = hints.get(i);
            kit.workbench.run(ctrl ? "usages" : "showUsages", Subject.of(h.sym(), h.sym().name()).at(() -> code.boundsOfHint(i)));
        });
    }

    // ------------------------------------------------------------------ the code

    void show(SourceDocument d, CodeDocument text) {
        doc = d;
        members = Members.NONE;
        hints = List.of();
        setText(text, d.java() ? Language.JAVA : Language.BYTECODE);
        findMembers();
    }

    /** The code, or null while it is being read. */
    SourceDocument document() {
        return doc;
    }

    Members members() {
        return members;
    }

    /** Reads from the index what the class declares; again when the index has grown. */
    void findMembers() {
        SourceDocument d = doc;
        if (d == null || !d.java()) {
            return;
        }
        WorkspaceIndex index = kit.lens.workspace().index();
        kit.later(Priority.NAVIGATE, () -> Members.find(index, d), found -> {
            if (doc != d) {
                return;
            }
            if (!found.equals(members)) {
                members = found;
                kit.editors().contentChanged(editor);
            }
            countUsages(index, d, found);
        });
    }

    /** Puts the number of usages over each method. A class with a thousand methods takes a moment. */
    private void countUsages(WorkspaceIndex index, SourceDocument d, Members m) {
        int me = ++counted;
        kit.later(Priority.NAVIGATE, () -> UsageHints.find(index, d, m, () -> me != counted), found -> {
            if (me == counted && !found.equals(hints)) {
                hints = found;
                code.setHints(found.stream().map(h -> new CodeView.Hint(h.line() - 1, h.text())).toList());
            }
        }, error -> kit.services.messages().log(Messages.Level.WARNING, "Can't count the usages in " + editor.name() + ": " + Messages.reason(error), Messages.trace(error)));
    }

    @Override
    void closed() {
        super.closed();
        counted++; // nobody waits for them any more
    }

    @Override
    int originalLine() {
        SourceDocument d = doc;
        return d == null || !isReady() ? 0 : d.lineMap().isEmpty() ? 0 : d.lineMap().originalLineOf(line());
    }

    /** A line without a number of its own, such as the head of a method, stands for what is declared there. */
    @Override
    Place elsewhere() {
        Place p = super.elsewhere();
        Members.Line m = p == null && isReady() ? members.at(line()) : null;
        return m == null ? p : new Place.Declaration(Target.of(m.sym()));
    }

    @Override
    int lineOf(int original) {
        return doc.lineMap().isEmpty() ? doc.engineId().equals("source") ? original : 0 : doc.lineMap().outputLineOf(original);
    }

    // ------------------------------------------------------------------ places

    @Override
    void arrive(Place p) {
        if (!(p instanceof Place.Declaration wanted)) {
            super.arrive(p);
            return;
        }
        // Looking for a declaration reads the whole text; the longest class has 250,000 lines.
        SourceDocument d = doc;
        Target t = wanted.target();
        onTheWay(p);
        kit.later(Priority.DECOMPILE, () -> declarationLine(d, t), line -> {
            if (!found(p) || doc != d) {
                return;
            }
            if (line > 0) {
                selectName(line, Symbols.nameInText(t));
            } else {
                kit.hint(t.label() + " has no line of its own here");
            }
        });
    }

    /** Line that declares a member; for one the compiler made, that of its class. */
    private static int declarationLine(SourceDocument d, Target t) {
        int line = DeclarationFinder.find(d, t.internalName(), t.memberName(), t.memberDesc(), t.sym() == null ? 0 : t.sym().line());
        return line > 0 || t.memberName() == null ? line : DeclarationFinder.find(d, t.internalName(), null, null, 0);
    }

    // ------------------------------------------------------------------ names

    /** Start and end of the name at an offset, or null. */
    private int[] nameAt(int offset) {
        SourceDocument d = doc;
        return d == null || !d.java() ? null : JavaText.identifierAt(d.text(), offset);
    }

    boolean isOnName() {
        return isReady() && nameAt(offset()) != null;
    }

    /**
     * What Find Usages and Copy Reference mean at the caret: a declaration on this line gives exactly
     * that member; otherwise the resolver decides. Beside all names it is what the line declares.
     * Null when there is nothing the index knows.
     */
    Sym symbol() {
        return isReady() ? symbol(offset()) : null;
    }

    @Override
    Callable<Sym> symbolAt(int offset) {
        return nameAt(offset) == null && declaredAt(offset) == null ? null : () -> symbol(offset);
    }

    private Sym declaredAt(int offset) {
        return doc == null || !doc.java() ? null : members.declaredOn(code.document().lines().lineOf(offset) + 1);
    }

    private Sym symbol(int offset) {
        int[] name = nameAt(offset);
        if (name == null) {
            return declaredAt(offset);
        }
        SourceDocument d = doc;
        Sym declared = members.declared(code.document().lines().lineOf(name[0]) + 1, d.text().substring(name[0], name[1]));
        if (declared != null) {
            return declared;
        }
        SymbolResolver.UsageTarget t = kit.lens.resolver().usageTarget(d, name[0]);
        return t == null ? declaredAt(offset) : t.sym();
    }

    @Override
    int[] linkAt(int offset) {
        int[] name = nameAt(offset);
        return name == null || kit.lens.resolver().resolve(doc, offset).isEmpty() ? null : name;
    }

    @Override
    void follow(int offset, How how) {
        SourceDocument d = doc;
        int[] name = nameAt(offset);
        if (name == null) {
            kit.hint("No declaration found here. Put the caret on a class, method or field name.");
            return;
        }
        String text = d.text().substring(name[0], name[1]);
        find(() -> kit.lens.resolver().resolve(d, offset), targets -> {
            if (targets.isEmpty()) {
                kit.hint("No declaration of " + text + " found in the open archives");
            } else {
                kit.workbench.navigator().open(targets, "Declarations of " + text, how);
            }
        });
    }

    @Override
    QuickInfo.Card infoAt(int offset) {
        int[] name = nameAt(offset);
        if (name == null) {
            return null;
        }
        List<Target> targets = kit.lens.resolver().resolve(doc, offset);
        if (targets.isEmpty()) {
            return null;
        }
        Symbols.Info i = Symbols.info(targets);
        List<String> facts = i.from() == null ? List.of(i.detail()) : List.of(i.detail(), i.from());
        QuickInfo.Action open = new QuickInfo.Action("Go to declaration", () -> kit.workbench.navigator().open(targets, "Declarations", How.KEEP));
        return i.sym() == null ? new QuickInfo.Card(name[0], name[1], i.title(), facts, null, null, List.of(open))
                : new QuickInfo.Card(name[0], name[1], i.title(), facts, "Counting usages…", () -> usages(i.sym()), List.of(open));
    }

    private String usages(Sym s) {
        return Texts.count(kit.lens.workspace().index().usages(s, () -> false).size(), "usage", "usages");
    }

    @Override
    List<MenuItem> places() {
        return kit.menus().items("declaration", "implementation", "usages", "typeHierarchy", "callHierarchy", "callTrace", "quickInfo");
    }
}
