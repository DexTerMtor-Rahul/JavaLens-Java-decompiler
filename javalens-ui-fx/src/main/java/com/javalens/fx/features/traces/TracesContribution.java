package com.javalens.fx.features.traces;

import com.javalens.fx.workbench.Contribution;
import com.javalens.fx.workbench.Workbench;
import com.javalens.ui.common.platform.Command;
import com.javalens.ui.common.platform.Command.Menu;
import com.javalens.ui.common.platform.Dock;
import com.javalens.ui.common.platform.Layout;
import com.javalens.ui.common.trace.StackTrace;
import javafx.scene.input.Clipboard;

import java.util.List;

/** Stack traces from the clipboard, as a way into the code. */
public final class TracesContribution implements Contribution {
    private Workbench workbench;
    private TracesView view;

    @Override
    public void contribute(Workbench w) {
        workbench = w;
        w.addView(new Layout.View(TracesView.ID, "Stack Traces", "paste", Dock.BOTTOM, false), this::view);
        w.services().commands().add(Command.of("pasteTrace", "Paste Stack Trace", this::paste).icon("paste").in(Menu.TOOLS, 20, 2));
    }

    private TracesView view() {
        if (view == null) {
            view = new TracesView(workbench);
        }
        return view;
    }

    private void paste() {
        String text = Clipboard.getSystemClipboard().getString();
        List<StackTrace> found = text == null ? List.of() : StackTrace.parse(text);
        view().add(found);
        workbench.showView(TracesView.ID);
        if (found.isEmpty()) {
            workbench.services().messages().hint(text == null || text.isBlank() ? "The clipboard has no text. Copy a stack trace first"
                    : "The text in the clipboard has no stack trace");
        }
    }
}
