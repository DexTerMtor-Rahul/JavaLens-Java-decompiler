package com.javalens.fx.features.editor;

import com.javalens.core.TaskScheduler.Priority;
import com.javalens.fx.workbench.EditorArea.How;
import com.javalens.ui.common.editor.Place;
import com.javalens.ui.common.editor.TextLinks;
import com.javalens.ui.common.text.CodeDocument;
import com.javalens.ui.common.text.Language;

import java.util.List;

/** A text file. Classes and files it names, and the lines of stack traces, are links. */
final class LinkedPane extends TextPane {
    private volatile TextLinks links = TextLinks.NONE;

    LinkedPane(FileEditor editor) {
        super(editor, View.TEXT);
    }

    void show(CodeDocument text, Language l) {
        setText(text, l);
        findLinks();
    }

    /** Again when the index has grown, because only what is open is a link. */
    void findLinks() {
        String text = text();
        kit.later(Priority.SEARCH, () -> TextLinks.find(kit.lens, editor.entry, text), found -> links = found);
    }

    @Override
    int[] linkAt(int offset) {
        TextLinks.Link l = links.at(offset);
        return l == null ? null : new int[]{l.start(), l.end()};
    }

    @Override
    void follow(int offset, How how) {
        TextLinks.Link l = links.at(offset);
        if (l == null) {
            kit.hint("Nothing of the open archives is named here");
        } else if (l.goal() instanceof TextLinks.ToSymbol s) {
            kit.workbench.navigator().open(s.sym(), how);
        } else if (l.goal() instanceof TextLinks.ToFile f) {
            kit.editors().open(f.entry(), null, how);
        } else if (l.goal() instanceof TextLinks.ToLine to) {
            kit.workbench.navigator().openClass(to.internalName(), new Place.Original(to.line()), how);
        }
    }

    @Override
    QuickInfo.Card infoAt(int offset) {
        TextLinks.Link l = links.at(offset);
        return l == null ? null : new QuickInfo.Card(l.start(), l.end(), l.tip(), List.of("Ctrl+Click or " + kit.menus().key("declaration") + " opens it"));
    }
}
