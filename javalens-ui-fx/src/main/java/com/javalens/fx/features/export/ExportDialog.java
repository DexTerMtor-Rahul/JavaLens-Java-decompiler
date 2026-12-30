package com.javalens.fx.features.export;

import com.javalens.api.vfs.Archive;
import com.javalens.core.ExportService;
import com.javalens.core.ExportService.Contents;
import com.javalens.core.ExportService.Layout;
import com.javalens.core.ExportService.SourceOptions;
import com.javalens.core.Settings;
import com.javalens.core.TaskScheduler.Priority;
import com.javalens.fx.components.ChoiceBar;
import com.javalens.fx.components.Dialog;
import com.javalens.fx.components.Fields;
import com.javalens.fx.components.Form;
import com.javalens.fx.components.Texts;
import com.javalens.ui.common.platform.Messages;
import com.javalens.ui.common.platform.Services;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;

import java.util.List;
import java.util.function.Consumer;

/** Asks what to export and how. It says beforehand what that will be. */
final class ExportDialog {
    /**
     * What was chosen.
     *
     * @param zip false for a folder
     */
    record Order(ExportSource source, Archive archive, Layout layout, boolean zip, SourceOptions options) {
    }

    private record Found(Archive archive, Contents contents) {
    }

    private final Services services;
    private final Dialog dialog;
    private final Label says = Texts.wrapped(Texts.muted(""));
    private final ComboBox<ExportSource> source;
    private final ComboBox<Layout> layout;
    private final ChoiceBar<Boolean> zip = ChoiceBar.segments("Save as");
    private Archive archive;

    /** @param sources the first one is chosen at the start */
    ExportDialog(Services services, List<ExportSource> sources, Consumer<Order> done) {
        this.services = services;
        Settings now = services.lens().settings();
        source = Fields.choice("What to export", sources, sources.get(0), ExportSource::name, s -> look());
        layout = Fields.choice("Arranged as", List.of(Layout.GRADLE, Layout.MAVEN, Layout.SOURCES_ONLY),
                sources.get(0).isWhole() ? Layout.GRADLE : Layout.SOURCES_ONLY, ExportDialog::label, l -> { });
        zip.add(true, "ZIP file").add(false, "Folder").setValue(true);
        Form form = new Form().row("What to export", null, source).wide("", says)
                .row("Arranged as", "A project can be opened in an editor and compiled.", layout)
                .row("Save as", null, zip)
                .row("Original line numbers", "In front of each line, so stack traces can be read against the files.",
                        Fields.onOff("Original line numbers", now.saveOriginalLineNumbers, on -> services.preferences().change(s -> s.saveOriginalLineNumbers = on)))
                .row("Header in each file", "Where the class is from, its Java version and the engine.",
                        Fields.onOff("Header in each file", now.saveMetadataHeader, on -> services.preferences().change(s -> s.saveMetadataHeader = on)));
        dialog = new Dialog("Export sources", form).cancel("Cancel").primary("Export…", () -> done.accept(new Order(source.getValue(), archive,
                layout.getValue(), zip.getValue(), services.lens().export().savedOptions())));
        look();
    }

    private static String label(Layout l) {
        return switch (l) {
            case GRADLE -> "Gradle project";
            case MAVEN -> "Maven project";
            case SOURCES_ONLY -> "Only the files";
        };
    }

    Dialog dialog() {
        return dialog;
    }

    private void look() {
        ExportSource s = source.getValue();
        archive = null;
        blocked("Looking into " + s.name() + "…");
        services.later(Priority.NAVIGATE, () -> {
            Archive a = s.open();
            return new Found(a, ExportService.contents(a, s.folders()));
        }, f -> {
            if (source.getValue() == s) {
                found(f);
            }
        }, e -> {
            if (source.getValue() == s) {
                blocked("Can't read " + s.name() + ": " + Messages.reason(e));
            }
        });
    }

    private void blocked(String reason) {
        says.setText(reason);
        dialog.setBlocked(reason);
    }

    private void found(Found f) {
        Contents c = f.contents();
        if (c.classes() + c.files() + c.archives() == 0) {
            blocked("There is nothing in it to export.");
            return;
        }
        archive = f.archive();
        dialog.setBlocked(null);
        says.setText(text(c));
    }

    private static String text(Contents c) {
        String files = c.files() == 0 ? "" : "opies " + Texts.count(c.files(), "other file", "other files") + ".";
        String first = c.classes() == 0 ? "It has no classes of its own." + (files.isEmpty() ? "" : " C" + files)
                : "Decompiles " + Texts.count(c.classes(), "class", "classes") + (files.isEmpty() ? "." : " and c" + files);
        return c.archives() == 0 ? first : first + (c.archives() == 1 ? " The archive in it is copied to libs as it is. To export its sources, choose it in the Project panel."
                : " The " + Texts.count(c.archives()) + " archives in it are copied to libs as they are. To export the sources of one, choose it in the Project panel.");
    }
}
