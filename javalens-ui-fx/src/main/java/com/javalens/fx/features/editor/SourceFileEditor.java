package com.javalens.fx.features.editor;

import com.javalens.api.vfs.Entry;
import com.javalens.core.SourceDocument;
import com.javalens.core.TaskScheduler.Priority;
import com.javalens.fx.components.Buttons;
import com.javalens.fx.components.InfoBar;
import com.javalens.fx.components.Tone;
import com.javalens.fx.workbench.EditorArea.How;
import com.javalens.ui.common.editor.JavaSource;
import com.javalens.ui.common.editor.Place;
import com.javalens.ui.common.platform.Messages;
import com.javalens.ui.common.text.CodeDocument;
import com.javalens.ui.common.text.FileText;
import com.javalens.ui.common.text.Language;

import java.util.List;

/** A {@code .java} file in an archive or folder. Names in it lead to their declarations as in decompiled code. */
final class SourceFileEditor extends JavaEditor {
    private record Loaded(SourceDocument doc, CodeDocument text) {
    }

    SourceFileEditor(Kit kit, Entry entry) {
        super(kit, entry);
    }

    @Override
    public boolean isUnreadable() {
        return false; // the file itself says so in its place
    }

    @Override
    void start() {
        setViews(View.SOURCE, View.HEX);
        load();
    }

    @Override
    Pane make(View v) {
        return v == View.HEX ? new HexPane(this, null) : new JavaPane(this);
    }

    private void load() {
        JavaPane p = source();
        p.state.showLoading("Reading " + entry.name() + "…", null);
        later(Priority.DECOMPILE, () -> {
            String text = FileText.of(entry.open().readAll());
            return new Loaded(JavaSource.document(entry, text), TextPane.firstLook(Language.JAVA, text, new int[0]));
        }, l -> {
            p.show(l.doc(), l.text());
            changed();
            findClass();
        }, error -> p.state.showError("This file can't be read: " + Messages.reason(error), this::load));
    }

    /** Offers the class when it is open too. Again when the index has grown. */
    void findClass() {
        SourceDocument d = document();
        if (d == null) {
            return;
        }
        later(Priority.SEARCH, () -> !kit.lens.workspace().index().findTypes(d.internalName()).isEmpty(), found ->
                setBar(!found ? null : new InfoBar(Tone.INFO, "Original source of " + d.internalName().replace('/', '.'),
                        List.of(Buttons.link("Show decompiled", () -> kit.services.commands().run("toggleSource"))), null)), error -> { });
    }

    void showDecompiled() {
        SourceDocument d = document();
        if (d == null) {
            kit.hint("The file is still being read");
        } else {
            kit.workbench.navigator().openClass(d.internalName(), new Place.Original(line()), How.KEEP);
        }
    }
}
