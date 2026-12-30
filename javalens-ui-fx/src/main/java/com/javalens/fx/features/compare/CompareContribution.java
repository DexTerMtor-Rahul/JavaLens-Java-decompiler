package com.javalens.fx.features.compare;

import com.javalens.api.vfs.Entry;
import com.javalens.core.SourceDocument;
import com.javalens.fx.theme.AppTheme;
import com.javalens.fx.workbench.ClassEditor;
import com.javalens.fx.workbench.Contribution;
import com.javalens.fx.workbench.Editor;
import com.javalens.fx.workbench.EditorArea.How;
import com.javalens.fx.workbench.EditorProvider;
import com.javalens.fx.workbench.Workbench;
import com.javalens.ui.common.compare.Output;
import com.javalens.ui.common.editor.EditorPrefs;
import com.javalens.ui.common.editor.EntryKey;
import com.javalens.ui.common.editor.Place;
import com.javalens.ui.common.platform.Command;
import com.javalens.ui.common.platform.Command.Menu;
import com.javalens.ui.common.platform.ContextKey;

import java.io.IOException;
import java.util.List;
import java.util.stream.Stream;

/** What several engines make of a class, side by side, and whether their code can be compiled again. */
public final class CompareContribution implements Contribution {
    private static final String KEY = "compare:";

    private Workbench workbench;

    @Override
    public void contribute(Workbench w) {
        workbench = w;
        w.addEditor(new EditorProvider() {
            @Override
            public Object accept(Object input) {
                return input instanceof Comparison ? input : null;
            }

            @Override
            public Editor open(Object accepted) {
                return new CompareEditor(w, (Comparison) accepted);
            }

            @Override
            public String key(Object accepted) {
                return KEY + EntryKey.of(((Comparison) accepted).entry());
            }

            @Override
            public Object find(String key) throws IOException {
                Entry e = key.startsWith(KEY) ? EntryKey.find(w.services().lens().workspace().roots(), key.substring(KEY.length())) : null;
                return e == null ? null : new Comparison(e);
            }
        });
        w.services().commands().add(
                Command.of("compare", "Compare Engines", this::compare).icon("compare").in(Menu.TOOLS, 10, 1).needs(ContextKey.CLASS_OPEN),
                Command.of("recompileCheck", "Recompile Check", this::recompile).icon("run").in(Menu.TOOLS, 10, 3).needs(ContextKey.CLASS_OPEN)
                        .blockedWhen(() -> front().document() == null ? "The class is still being decompiled" : null));
        AppTheme.follow(this, CompareContribution::look);
        w.services().preferences().follow(s -> List.of(EditorPrefs.of(s), s.editorFontSize), x -> look());
    }

    private void look() {
        open().forEach(CompareEditor::look);
    }

    private Stream<CompareEditor> open() {
        return workbench.editors().editors().stream().filter(CompareEditor.class::isInstance).map(CompareEditor.class::cast);
    }

    private ClassEditor front() {
        return (ClassEditor) workbench.editors().current();
    }

    /** At the statement the caret is on, or the first one after it. */
    private void compare() {
        ClassEditor c = front();
        SourceDocument d = c.document();
        Place at = null;
        if (d != null && c.line() > 1) {
            Output o = new Output(d);
            int line = o.originalOf(o.mappedFrom(c.line()));
            at = line == 0 ? null : new Place.Original(line);
        }
        workbench.editors().open(new Comparison((Entry) c.input()), at, How.KEEP);
    }

    private void recompile() {
        ClassEditor c = front();
        Recompiling.check(workbench, c.document(), line -> {
            workbench.editors().open(c.input(), new Place.Line(line), How.KEEP);
        });
    }
}
