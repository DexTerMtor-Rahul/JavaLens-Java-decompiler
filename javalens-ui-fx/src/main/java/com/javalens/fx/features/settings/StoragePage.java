package com.javalens.fx.features.settings;

import com.javalens.core.CacheJanitor;
import com.javalens.core.TaskScheduler.Priority;
import com.javalens.fx.components.Availability;
import com.javalens.fx.components.Buttons;
import com.javalens.fx.components.Dialog;
import com.javalens.fx.components.FileDialogs;
import com.javalens.fx.components.Form;
import com.javalens.fx.components.Texts;
import com.javalens.fx.workbench.Workbench;
import com.javalens.ui.common.platform.Messages;
import com.javalens.ui.common.platform.Messages.Level;
import javafx.beans.property.SimpleStringProperty;
import javafx.scene.control.Button;
import javafx.scene.layout.HBox;

import java.io.File;
import java.nio.file.Path;

/** Where the caches are, how large they may get and how to empty them. */
final class StoragePage {
    private final Workbench workbench;
    private final Binder bind;
    private final CacheJanitor janitor;
    private final SimpleStringProperty folder = new SimpleStringProperty();
    private final SimpleStringProperty usage = new SimpleStringProperty();
    private final Button normal = Buttons.normal("Default", () -> move(""));
    private final Button clear = Buttons.danger("Clear Caches…", this::askToClear);

    StoragePage(Workbench w, Binder bind) {
        workbench = w;
        this.bind = bind;
        janitor = w.services().lens().cacheJanitor();
    }

    Form form() {
        showFolder();
        bind.onRefresh(this::showFolder);
        Availability.set(clear, janitor == null ? "The caches of this session are not kept on the disk" : null);
        measure();
        HBox tools = new HBox(Buttons.normal("Browse…", "folder", this::browse), normal);
        tools.getStyleClass().add("jl-settings-tools");
        return new Form()
                .section("Caches")
                .note("Indexes, archives inside archives and decompiled classes are kept on the disk. So a large EAR takes little memory and opens fast the next time.")
                .liveRow("Folder", folder, tools).alsoFoundBy("cache location path directory disk")
                .row("Size limit", "Beyond it, what was not used for the longest time is deleted first.",
                        bind.number("Size limit", 256, 1_048_576, 256, "MB", s -> s.cacheLimitMb, (s, v) -> {
                            s.cacheLimitMb = v;
                            workbench.services().lens().trimCachesInBackground();
                        })).alsoFoundBy("cache")
                .liveRow("In use", usage, clear).alsoFoundBy("cache delete free space");
    }

    // ------------------------------------------------------------------ the folder

    private Path usual() {
        return workbench.services().lens().home().root().resolve("cache");
    }

    private Path chosen() {
        String dir = bind.settings().cacheDir;
        return dir == null || dir.isBlank() ? usual() : Path.of(dir);
    }

    private void showFolder() {
        Path now = workbench.services().lens().home().cacheRoot();
        folder.set(chosen().equals(now) ? now.toString() : chosen() + "  –  after JavaLens is started again. Until then: " + now);
        Availability.set(normal, chosen().equals(usual()) ? "This is the default folder" : null);
    }

    private void browse() {
        File start = chosen().toFile();
        File f = FileDialogs.folder(workbench.stage(), "Folder for the caches", start.isDirectory() ? start : null);
        if (f != null) {
            move(f.toPath().equals(usual()) ? "" : f.getAbsolutePath());
        }
    }

    private void move(String to) {
        workbench.services().preferences().change(s -> s.cacheDir = to);
    }

    // ------------------------------------------------------------------ what is in it

    private void measure() {
        if (janitor == null) {
            usage.set("The caches of this session are only in memory.");
            return;
        }
        usage.set("Measuring…");
        workbench.services().later(Priority.NAVIGATE, janitor::usage, u -> usage.set(size(u.total()) + ": indexes " + size(u.index())
                + ", archives inside archives " + size(u.nested()) + ", decompiled classes " + size(u.decompiled())),
                e -> usage.set("The folder can't be read: " + Messages.reason(e)));
    }

    private void askToClear() {
        workbench.ask(new Dialog("Clear the caches?", Texts.wrapped(Texts.body(
                "Indexes and decompiled classes are deleted. Nothing of yours is lost, but archives take as long to open as the first time.")))
                .cancel("Cancel").danger("Clear Caches", this::clear));
    }

    private void clear() {
        usage.set("Clearing…");
        workbench.services().tasks().run("Clearing the caches", Priority.NAVIGATE, t -> janitor.clear()).whenComplete((r, e) -> workbench.services().ui().execute(() -> {
            if (e != null) {
                workbench.services().messages().error("Can't clear the caches: " + Messages.reason(e), e);
            } else {
                workbench.services().messages().toast(Level.SUCCESS, size(r.bytesFreed()) + " freed" + (r.filesKept() == 0 ? ""
                        : ". " + Texts.count(r.filesKept(), "file", "files") + " of open archives stay until they are closed"), null);
            }
            measure();
        }));
    }

    static String size(long bytes) {
        return bytes >= 1_000_000_000 ? String.format(java.util.Locale.ENGLISH, "%.1f GB", bytes / 1e9) : Texts.count(Math.round(bytes / 1e6)) + " MB";
    }
}
