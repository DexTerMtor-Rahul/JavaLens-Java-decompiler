package com.javalens.fx.features.editor;

import com.javalens.api.vfs.Entry;
import com.javalens.core.TaskScheduler.Priority;
import com.javalens.ui.common.platform.Messages;
import com.javalens.ui.common.text.CodeDocument;
import com.javalens.ui.common.text.FileText;
import com.javalens.ui.common.text.Language;
import javafx.scene.image.Image;

import java.io.ByteArrayInputStream;
import java.util.List;
import java.util.Locale;

/** Any other file: as text, as a picture, or as bytes when it is neither. */
final class ResourceEditor extends FileEditor {
    private static final List<String> PICTURES = List.of(".png", ".gif", ".jpg", ".jpeg", ".bmp");

    /** @param text  null when it isn't text
     *  @param image null when it isn't a picture */
    private record Loaded(byte[] bytes, CodeDocument text, Image image) {
    }

    private final Language language;
    private Loaded loaded;

    ResourceEditor(Kit kit, Entry entry) {
        super(kit, entry);
        language = Language.of(entry.path());
    }

    @Override
    void start() {
        showLoading("Reading " + entry.name() + "…");
        later(Priority.DECOMPILE, this::read, l -> {
            loaded = l;
            if (l.image() != null) {
                setViews(View.IMAGE, View.HEX);
            } else if (l.text() != null && language == Language.MARKDOWN) {
                setViews(View.PREVIEW, View.TEXT, View.HEX);
            } else if (l.text() != null) {
                setViews(View.TEXT, View.HEX);
            } else {
                setViews(View.HEX);
            }
            loaded = null; // the views have what they need
        }, error -> showError("This file can't be read: " + Messages.reason(error), this::start));
    }

    private Loaded read() throws java.io.IOException {
        byte[] bytes = entry.open().readAll();
        String name = entry.name().toLowerCase(Locale.ROOT);
        if (PICTURES.stream().anyMatch(name::endsWith)) {
            Image image = new Image(new ByteArrayInputStream(bytes));
            if (!image.isError() && image.getWidth() > 0) {
                return new Loaded(bytes, null, image);
            }
        }
        return new Loaded(bytes, FileText.isBinary(bytes) ? null : TextPane.firstLook(language, FileText.of(bytes), new int[0]), null);
    }

    @Override
    Pane make(View v) {
        switch (v) {
            case IMAGE -> {
                return new ImagePane(this, loaded.image(), loaded.bytes().length);
            }
            case PREVIEW -> {
                return new MarkdownPane(this, loaded.text().text());
            }
            case TEXT -> {
                LinkedPane p = new LinkedPane(this);
                if (loaded != null) {
                    p.show(loaded.text(), language);
                } else {
                    loadText(p);
                }
                return p;
            }
            default -> {
                return new HexPane(this, loaded == null ? null : loaded.bytes());
            }
        }
    }

    /** Only needed when Text isn't the default view (a Markdown file opens to Preview instead). */
    private void loadText(LinkedPane p) {
        p.state.showLoading("Reading " + entry.name() + "…", null);
        later(Priority.DECOMPILE, () -> {
            byte[] bytes = entry.open().readAll();
            return FileText.isBinary(bytes) ? null : TextPane.firstLook(language, FileText.of(bytes), new int[0]);
        }, doc -> {
            if (doc == null) {
                p.state.showError("This file can't be read as text", null);
            } else {
                p.show(doc, language);
            }
        }, error -> p.state.showError("This file can't be read: " + Messages.reason(error), () -> loadText(p)));
    }
}
