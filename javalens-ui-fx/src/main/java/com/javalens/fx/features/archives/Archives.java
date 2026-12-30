package com.javalens.fx.features.archives;

import com.javalens.api.vfs.Archive;
import com.javalens.api.vfs.ArchiveFormat;
import com.javalens.api.vfs.Entry;
import com.javalens.core.Settings;
import com.javalens.core.TaskScheduler;
import com.javalens.core.Workspace;
import com.javalens.core.WorkspaceListener;
import com.javalens.fx.components.Dialog;
import com.javalens.fx.components.FileDialogs;
import com.javalens.fx.components.Texts;
import com.javalens.fx.workbench.Workbench;
import com.javalens.index.WorkspaceIndex;
import com.javalens.ui.common.platform.ContextKey;
import com.javalens.ui.common.platform.Messages;
import com.javalens.ui.common.platform.OpenFilters;
import com.javalens.ui.common.platform.Services;
import com.javalens.ui.common.platform.Tasks;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Opening and closing archives and folders, and the indexing that follows. */
final class Archives {
    /** Progress arrives for every file; the eye needs a few a second. */
    private static final long PROGRESS_MS = 120;

    private final Workbench workbench;
    private final Services services;
    private final Workspace workspace;
    private final Settings settings;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private Tasks.Task indexing;

    Archives(Workbench workbench) {
        this.workbench = workbench;
        services = workbench.services();
        workspace = services.lens().workspace();
        settings = services.lens().settings();
        workspace.addListener(new WorkspaceListener() {
            private volatile long last;

            @Override
            public void archivesChanged() {
                services.ui().execute(Archives.this::changed);
            }

            @Override
            public void indexProgress(int done, int total, String current) {
                long now = System.currentTimeMillis();
                if (now - last >= PROGRESS_MS || done >= total) {
                    last = now;
                    services.ui().execute(() -> progress(done, total, current));
                }
            }

            @Override
            public void indexChanged(WorkspaceIndex index, boolean complete) {
                services.ui().execute(Archives.this::indexed);
            }

            @Override
            public void problem(String message, Throwable cause) {
                services.messages().log(Messages.Level.WARNING, message, cause == null ? null : Messages.trace(cause));
            }
        });
        services.context().set(ContextKey.RECENT_ARCHIVE, !recent(1).isEmpty());
    }

    /** Called when archives were opened or closed, the index grew or the recent list changed. UI thread. */
    void onChange(Runnable r) {
        listeners.add(r);
    }

    private void tell() {
        listeners.forEach(Runnable::run);
    }

    List<Archive> roots() {
        return workspace.roots();
    }

    WorkspaceIndex index() {
        return workspace.index();
    }

    private void changed() {
        List<Archive> roots = roots();
        services.context().set(ContextKey.ARCHIVE_OPEN, !roots.isEmpty());
        services.context().set(ContextKey.RECENT_ARCHIVE, !recent(1).isEmpty());
        workbench.setPlace(roots.isEmpty() ? null : roots.get(0).name() + (roots.size() > 1 ? " and " + (roots.size() - 1) + " more" : ""));
        services.session().setArchives(roots.stream().filter(a -> a.format() != ArchiveFormat.JRT).map(Archive::location).toList());
        services.session().save();
        indexed();
    }

    // ------------------------------------------------------------------ opening

    void askForFiles() {
        List<FileDialogs.Type> types = OpenFilters.all().stream()
                .map(f -> new FileDialogs.Type(f.text(), f.extensions().stream().map(e -> "*." + e).toList())).toList();
        open(FileDialogs.open(workbench.stage(), "Open archives, classes, sources or logs", start(), types).stream().map(File::toPath).toList());
    }

    void askForFolder() {
        File f = FileDialogs.folder(workbench.stage(), "Open a folder", start());
        if (f != null) {
            open(List.of(f.toPath()));
        }
    }

    private File start() {
        return OpenFilters.startFolder(settings.recentFiles);
    }

    void open(List<Path> files) {
        openNext(List.copyOf(files).iterator(), () -> { });
    }

    /** Opens the archives of the last session and then the files that were open. */
    void reopen(List<Path> last) {
        openNext(List.copyOf(last).iterator(), workbench::reopenFiles);
    }

    /** One after the other, so they keep their order in the tree and in the next session. */
    private void openNext(Iterator<Path> rest, Runnable then) {
        if (!rest.hasNext()) {
            then.run();
            return;
        }
        Path p = rest.next();
        workspace.open(p).whenComplete((a, error) -> services.ui().execute(() -> {
            if (error != null) {
                services.messages().error("Can't open " + name(p) + ": " + Messages.reason(error), error);
            } else {
                opened(a);
            }
            openNext(rest, then);
        }));
    }

    private void opened(Archive a) {
        services.messages().status(a.name() + " opened");
        if (indexing != null && indexing.isStopped()) {
            indexing.end(); // it belongs to the archives before this one
            indexing = null;
        }
        indexed();
        if (a.format() == ArchiveFormat.FILE || a.format() == ArchiveFormat.CLASS) {
            // A class, a source, a log or an XML file on its own: show it at once, not as a project.
            services.context().set(ContextKey.RECENT_ARCHIVE, !recent(1).isEmpty());
            a.allEntries().stream().filter(e -> !e.isDirectory()).findFirst().ifPresent((Entry e) -> workbench.editors().open(e));
        } else {
            workbench.showView("tw.project");
        }
    }

    private static String name(Path p) {
        return p.getFileName() == null ? p.toString() : p.getFileName().toString();
    }

    void openJdk() {
        services.preferences().change(s -> s.showJdkRuntime = true);
        if (roots().isEmpty()) {
            open(List.of(Path.of(System.getProperty("java.home"))));
        } else {
            tell();
            workbench.showView("tw.project");
        }
    }

    void close(Archive a) {
        workspace.close(a);
        services.messages().status(a.name() + " closed");
    }

    // ------------------------------------------------------------------ recent

    /** Archives of earlier that still exist, the latest first. */
    List<Path> recent(int most) {
        List<Path> found = new ArrayList<>();
        for (String r : new ArrayList<>(settings.recentFiles)) { // opening adds to it in the background
            try {
                Path p = Path.of(r);
                if (found.size() < most && Files.exists(p)) {
                    found.add(p);
                }
            } catch (InvalidPathException e) {
                // from a settings file edited by hand
            }
        }
        return found;
    }

    void forget(Path p) {
        services.preferences().change(s -> s.recentFiles.removeIf(r -> r.equals(p.toString())));
        services.context().set(ContextKey.RECENT_ARCHIVE, !recent(1).isEmpty());
        tell();
    }

    // ------------------------------------------------------------------ indexing

    private void progress(int done, int total, String current) {
        if (!workspace.isIndexing()) {
            return; // this report was overtaken by the end of the work
        }
        begin();
        indexing.report(done, total, total == 0 ? "opening " + current : 100L * done / total + "%");
    }

    /** Shows the work from its first moment. Looking for nested archives comes first and has no percentage. */
    private void begin() {
        if (indexing == null) {
            indexing = services.tasks().start("Indexing", workspace::stopIndexing);
            indexing.report(0, 0, "opening archives");
        }
    }

    private void indexed() {
        if (workspace.isIndexing()) {
            begin();
        } else if (indexing != null) {
            boolean stopped = indexing.isStopped();
            indexing.end();
            indexing = null;
            String classes = Texts.count(index().classCount(), "class", "classes");
            services.messages().status(!stopped ? "Indexed " + classes
                    : "Indexing stopped. Searches see " + (index().classCount() == 0 ? "nothing yet." : "only " + classes + "."));
        }
        services.context().set(ContextKey.INDEXING, workspace.isIndexing());
        services.context().set(ContextKey.INDEX_INCOMPLETE, !workspace.incompleteRoots().isEmpty() && !workspace.isIndexing());
        tell();
    }

    void stopIndexing() {
        if (indexing != null) {
            indexing.stop();
        }
    }

    void continueIndexing() {
        workspace.continueIndexing();
        indexed();
    }

    void askToRebuild() {
        workbench.ask(new Dialog("Rebuild the indexes?", Texts.wrapped(Texts.body(
                "JavaLens reads every open archive again. Searches find only part of the classes until it is done.")))
                .cancel("Cancel").primary("Rebuild", () -> services.later(TaskScheduler.Priority.NAVIGATE, () -> {
                    workspace.rebuildIndexes();
                    return null;
                }, done -> { }, e -> services.messages().error("Can't rebuild the indexes: " + Messages.reason(e), e))));
    }
}
