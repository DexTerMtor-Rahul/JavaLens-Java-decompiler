package com.javalens.fx.features.export;

import com.javalens.api.vfs.Archive;
import com.javalens.api.vfs.ArchiveFormat;
import com.javalens.api.vfs.Entry;
import com.javalens.api.vfs.EntryKind;
import com.javalens.core.ExportService;
import com.javalens.core.ExportService.Report;
import com.javalens.core.SourceDocument;
import com.javalens.core.TaskScheduler.Priority;
import com.javalens.fx.components.Dialog;
import com.javalens.fx.components.Explorer;
import com.javalens.fx.components.Fields;
import com.javalens.fx.components.FileDialogs;
import com.javalens.fx.components.Rows;
import com.javalens.fx.components.Texts;
import com.javalens.fx.features.export.ExportDialog.Order;
import com.javalens.fx.workbench.AboutFile;
import com.javalens.fx.workbench.ClassEditor;
import com.javalens.fx.workbench.Contribution;
import com.javalens.fx.workbench.Editor;
import com.javalens.fx.workbench.Workbench;
import com.javalens.ui.common.platform.Command;
import com.javalens.ui.common.platform.Command.Menu;
import com.javalens.ui.common.platform.ContextKey;
import com.javalens.ui.common.platform.Messages;
import com.javalens.ui.common.platform.OpenFilters;
import com.javalens.ui.common.platform.Services;
import com.javalens.ui.common.search.SearchScope;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/** Saves the source of the open class, or of everything in an archive, folder or package. */
public final class ExportContribution implements Contribution {
    private Workbench workbench;
    private Services services;
    /** The folder that was chosen last. */
    private File last;
    /** What is being written now. */
    private final Set<Path> targets = new HashSet<>();

    @Override
    public void contribute(Workbench w) {
        workbench = w;
        services = w.services();
        services.commands().add(
                Command.of("saveSource", "Save Source As…", this::saveSource).icon("file-code").in(Menu.FILE, 20, 1)
                        .needs(ContextKey.CLASS_OPEN).blockedWhen(() -> document() == null ? "The class has no code yet" : null),
                Command.of("exportSources", "Export Sources…", this::export).icon("export").in(Menu.FILE, 20, 2)
                        .needs(ContextKey.ARCHIVE_OPEN).blockedWhen(() -> sources().isEmpty() ? "Only the JDK is open" : null));
    }

    private File start() {
        return last != null && last.isDirectory() ? last : OpenFilters.startFolder(services.lens().settings().recentFiles);
    }

    private Messages.Action explorer(Path p) {
        return new Messages.Action("Show in Explorer", () -> {
            if (!Explorer.show(p)) {
                services.messages().toast(Messages.Level.WARNING, p + " is not there any more", null);
            }
        });
    }

    // ------------------------------------------------------------------ one class

    private SourceDocument document() {
        return workbench.editors().current() instanceof ClassEditor c ? c.document() : null;
    }

    private void saveSource() {
        SourceDocument d = document();
        File f = FileDialogs.save(workbench.stage(), "Save the source of " + d.simpleName(), start(), d.simpleName() + ".java",
                new FileDialogs.Type("Java source", List.of("*.java")));
        if (f == null) {
            return;
        }
        last = f.getParentFile();
        services.later(Priority.NAVIGATE, () -> Files.writeString(f.toPath(), ExportService.format(d, services.lens().export().savedOptions()), StandardCharsets.UTF_8),
                p -> services.messages().toast(Messages.Level.SUCCESS, "Saved " + f.getName(), explorer(p)),
                e -> services.messages().error("Can't save " + f.getName() + ": " + Messages.reason(e), e));
    }

    // ------------------------------------------------------------------ many classes

    /** What the user is on comes first, then the archives around it, those of the open file, and the others. */
    private List<ExportSource> sources() {
        List<ExportSource> all = new ArrayList<>();
        SearchScope s = workbench.subject().scope();
        if (s != null && s.archive() != null) {
            Entry nested = s.folders().size() != 1 ? null : s.archive().find(s.folders().get(0)).filter(e -> e.kind() == EntryKind.ARCHIVE).orElse(null);
            if (nested != null) {
                all.add(new ExportSource(nested.name(), s.archive(), nested, List.of()));
            } else if (!s.folders().isEmpty()) {
                all.add(new ExportSource(s.label(), s.archive(), null, s.folders()));
            }
            addWithParents(all, s.archive());
        }
        Editor open = workbench.editors().current();
        Entry file = open == null ? null : open.input() instanceof Entry e ? e : open.input() instanceof AboutFile a ? a.entry() : null;
        if (file != null) {
            addWithParents(all, file.archive());
        }
        services.lens().workspace().roots().forEach(a -> addWithParents(all, a));
        return all;
    }

    private static void addWithParents(List<ExportSource> all, Archive from) {
        for (Archive a = from; a != null; a = a.parent()) {
            ExportSource s = ExportSource.of(a);
            if (a.format() != ArchiveFormat.JRT && all.stream().noneMatch(s::same)) {
                all.add(s);
            }
        }
    }

    private void export() {
        workbench.ask(new ExportDialog(services, sources(), this::chooseTarget).dialog());
    }

    private void chooseTarget(Order o) {
        String name = o.source().fileName();
        if (o.zip()) {
            File f = FileDialogs.save(workbench.stage(), "Export " + o.source().name(), start(), name + ".zip", new FileDialogs.Type("ZIP file", List.of("*.zip")));
            if (f != null) {
                last = f.getParentFile();
                write(o, f.toPath());
            }
            return;
        }
        File in = FileDialogs.folder(workbench.stage(), "Where to put the folder " + name, start());
        if (in == null) {
            return;
        }
        last = in;
        Path target = in.toPath().resolve(name);
        if (isFilled(target)) {
            workbench.ask(new Dialog("Write into " + name + "?", Texts.wrapped(Texts.body("The folder is there already and not empty. Files of the same name are replaced, all others stay.")))
                    .cancel("Cancel").danger("Replace Files", () -> write(o, target)));
        } else {
            write(o, target);
        }
    }

    private static boolean isFilled(Path dir) {
        if (!Files.isDirectory(dir)) {
            return false;
        }
        try (DirectoryStream<Path> s = Files.newDirectoryStream(dir)) {
            return s.iterator().hasNext();
        } catch (IOException e) {
            return true; // it can't be looked at, so better ask
        }
    }

    private void write(Order o, Path target) {
        if (!targets.add(target)) {
            services.messages().toast(Messages.Level.WARNING, target.getFileName() + " is being written already", null);
            return;
        }
        CompletableFuture<Report> work = services.tasks().run("Exporting " + o.source().name(), Priority.SEARCH, t -> {
            try {
                return services.lens().export().exportFolders(o.archive(), target, o.layout(), o.source().folders(), o.options(),
                        (done, total, current) -> t.report(done, total, Texts.count(done) + " of " + Texts.count(total) + " files"), t::isStopped);
            } finally {
                services.ui().execute(() -> targets.remove(target)); // a stopped export needs a moment to end
            }
        });
        work.whenComplete((r, e) -> services.ui().execute(() -> {
            if (work.isCancelled()) {
                services.messages().toast(Messages.Level.INFO, o.zip() ? "Export stopped. No ZIP file was written." : "Export stopped. What was written so far stays.",
                        o.zip() ? null : explorer(target));
            } else if (e != null) {
                services.messages().error("Can't export " + o.source().name() + ": " + Messages.reason(e), e);
            } else {
                written(r, target);
            }
        }));
    }

    private void written(Report r, Path target) {
        String what = Texts.count(r.classes(), "class", "classes") + (r.resources() == 0 ? "" : " and " + Texts.count(r.resources(), "other file", "other files"));
        if (r.failures() == 0) {
            services.messages().toast(Messages.Level.SUCCESS, "Exported " + what + " to " + target.getFileName(), explorer(target));
            return;
        }
        String problems = String.join("\n", r.problems());
        String title = Texts.count(r.failures(), "file is", "files are") + " missing in " + target.getFileName();
        services.messages().toast(Messages.Level.WARNING, title, problems, new Messages.Action("Show Problems", () -> workbench.ask(
                new Dialog(title, Fields.report("Problems", problems)).wide().cancel("Close").primary("Copy", () -> Rows.copy(problems)))));
    }
}
