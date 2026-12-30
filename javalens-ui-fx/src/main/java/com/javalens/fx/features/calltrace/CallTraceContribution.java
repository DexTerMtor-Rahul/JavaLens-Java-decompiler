package com.javalens.fx.features.calltrace;

import com.javalens.fx.workbench.ClassEditor;
import com.javalens.fx.workbench.Contribution;
import com.javalens.fx.workbench.Subject;
import com.javalens.fx.workbench.Workbench;
import com.javalens.index.Sym;
import com.javalens.ui.common.calltrace.CallTrace.Question;
import com.javalens.ui.common.editor.Symbols;
import com.javalens.ui.common.platform.Command;
import com.javalens.ui.common.platform.Command.Menu;
import com.javalens.ui.common.platform.Dock;
import com.javalens.ui.common.platform.Layout;

/** All ways from where the program starts to a class, method or field, and what is called from there on. */
public final class CallTraceContribution implements Contribution {
    private Workbench workbench;
    private CallTraceView view;

    @Override
    public void contribute(Workbench w) {
        workbench = w;
        w.addView(new Layout.View(CallTraceView.ID, "Call Trace", "route", Dock.BOTTOM, false), this::view);
        w.services().commands().add(Command.of("callTrace", "Show Call Trace", this::trace).icon("route").in(Menu.NAVIGATE, 30, 4));
    }

    private CallTraceView view() {
        if (view == null) {
            view = new CallTraceView(workbench);
        }
        return view;
    }

    private void trace() {
        Subject about = workbench.subject();
        workbench.navigator().symbol(about, s -> {
            if (!s.kind().isType() && !s.kind().isMember()) {
                workbench.services().messages().hint("Only a class, a method or a field has a call trace");
                return;
            }
            view().ask(new Question(s, workbench.services().preferences().get().includeLibrariesInSearch), variable(s, about.word()));
            workbench.showView(CallTraceView.ID);
        }, () -> workbench.services().messages().hint(workbench.editors().current() instanceof ClassEditor c && c.document() == null && !c.isUnreadable()
                ? "The class is still being read. Try again in a moment" : Symbols.NO_SYMBOL));
    }

    /** The name of a local variable or parameter, for which its class was found; null for anything else. */
    private static String variable(Sym s, String word) {
        return s.kind().isType() && word != null && !word.isEmpty() && Character.isLowerCase(word.charAt(0)) && !word.equals("this") && !word.equals(s.name()) ? word : null;
    }
}
