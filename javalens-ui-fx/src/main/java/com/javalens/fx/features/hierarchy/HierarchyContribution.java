package com.javalens.fx.features.hierarchy;

import com.javalens.fx.workbench.ClassEditor;
import com.javalens.fx.workbench.Contribution;
import com.javalens.fx.workbench.Workbench;
import com.javalens.index.Sym;
import com.javalens.index.SymbolKind;
import com.javalens.index.WorkspaceIndex;
import com.javalens.ui.common.editor.Symbols;
import com.javalens.ui.common.hierarchy.Hierarchy.Kind;
import com.javalens.ui.common.hierarchy.Hierarchy.Question;
import com.javalens.ui.common.platform.Command;
import com.javalens.ui.common.platform.Command.Menu;
import com.javalens.ui.common.platform.Dock;
import com.javalens.ui.common.platform.Layout;

/** Types above and below a class, callers and callees of a method. */
public final class HierarchyContribution implements Contribution {
    private static final String NO_METHOD = "No method here. Put the caret on the name of a method.";
    private static final String TOO_EARLY = "The class is still being read. Try again in a moment";

    private Workbench workbench;
    private HierarchyView view;

    @Override
    public void contribute(Workbench w) {
        workbench = w;
        w.addView(new Layout.View(HierarchyView.ID, "Hierarchy", "hierarchy", Dock.RIGHT, false), this::view);
        w.services().commands().add(
                Command.of("typeHierarchy", "Type Hierarchy", this::types).icon("hierarchy").in(Menu.NAVIGATE, 30, 1),
                Command.of("callHierarchy", "Callers", () -> calls(Kind.CALLERS)).icon("calls").in(Menu.NAVIGATE, 30, 2),
                Command.of("callees", "Callees", () -> calls(Kind.CALLEES)).in(Menu.NAVIGATE, 30, 3));
    }

    private HierarchyView view() {
        if (view == null) {
            view = new HierarchyView(workbench);
        }
        return view;
    }

    /** Of the name the user is on, or else of the class in front. */
    private void types() {
        workbench.navigator().symbol(workbench.subject(), s -> {
            WorkspaceIndex index = workbench.services().lens().workspace().index();
            String type = Symbols.typeOf(index, s);
            ask(Question.of(Kind.TYPE, s.owner().equals(type) ? s : index.findType(type).orElse(s), libraries()));
        }, () -> {
            Sym front = front();
            if (front != null) {
                ask(Question.of(Kind.TYPE, front, libraries()));
            } else {
                workbench.services().messages().hint(workbench.editors().current() instanceof ClassEditor ? TOO_EARLY : Symbols.NO_SYMBOL);
            }
        });
    }

    private Sym front() {
        return workbench.editors().current() instanceof ClassEditor c ? c.members().lines().stream().map(l -> l.sym()).filter(s -> s.kind().isType()).findFirst().orElse(null) : null;
    }

    private void calls(Kind kind) {
        workbench.navigator().symbol(workbench.subject(), s -> {
            if (s.kind().isMethod() || kind == Kind.CALLERS && s.kind() == SymbolKind.FIELD) {
                ask(Question.of(kind, s, libraries()));
            } else {
                workbench.services().messages().hint(NO_METHOD);
            }
        }, () -> workbench.services().messages().hint(workbench.editors().current() instanceof ClassEditor c
                && c.document() == null && !c.isUnreadable() ? TOO_EARLY : NO_METHOD));
    }

    private boolean libraries() {
        return workbench.services().preferences().get().includeLibrariesInSearch;
    }

    private void ask(Question q) {
        view().ask(q);
        workbench.showView(HierarchyView.ID);
    }
}
