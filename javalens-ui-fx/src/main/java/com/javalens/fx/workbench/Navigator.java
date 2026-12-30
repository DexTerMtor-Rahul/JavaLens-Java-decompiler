package com.javalens.fx.workbench;

import com.javalens.api.vfs.Archive;
import com.javalens.api.vfs.Entry;
import com.javalens.core.TaskScheduler;
import com.javalens.core.Workspace;
import com.javalens.core.nav.Target;
import com.javalens.fx.components.Chooser;
import com.javalens.fx.components.RowContent;
import com.javalens.index.Signatures;
import com.javalens.index.Sym;
import com.javalens.ui.common.editor.EntryKey;
import com.javalens.ui.common.editor.Place;
import com.javalens.ui.common.editor.Symbols;
import com.javalens.ui.common.icons.Glyph;
import com.javalens.ui.common.platform.Messages;
import com.javalens.ui.common.platform.Services;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

/**
 * Goes to classes, members and lines, wherever they are in the open archives. Whoever asks need
 * not know which file that is. When there is nothing to go to, it says so.
 */
public final class Navigator {
    private final Workbench workbench;
    private final Services services;

    Navigator(Workbench workbench) {
        this.workbench = workbench;
        services = workbench.services();
    }

    /** Goes to one of several places; asks which one when there is more than one. */
    public void open(List<Target> targets, String title, EditorArea.How how) {
        if (targets.size() == 1) {
            open(targets.get(0), how);
            return;
        }
        new Chooser<Target>(title, title, text -> targets.stream().filter(t -> name(t).toLowerCase(Locale.ROOT).contains(text.strip().toLowerCase(Locale.ROOT))).toList(),
                Navigator::row, "None of the " + targets.size() + " places contains that text", t -> {
            open(t, EditorArea.How.KEEP);
            return true;
        }, t -> {
            open(t, EditorArea.How.BESIDE);
            return true;
        }).show(workbench.stage());
    }

    private static String name(Target t) {
        return t.sym() == null ? t.label() : Signatures.qualified(t.sym());
    }

    private static RowContent row(Target t) {
        Sym s = t.sym();
        return RowContent.of(s == null ? Glyph.of(t.kind()) : Glyph.of(s.kind(), s.flags()), name(t)).detail(s == null ? null : s.archive().name());
    }

    public void open(Target t, EditorArea.How how) {
        Sym s = t.sym();
        if (s != null) {
            open(s, how);
        } else {
            openClass(t.internalName(), new Place.Declaration(t), how);
        }
    }

    public void open(Sym s, EditorArea.How how) {
        if (s.kind().isLiteral()) {
            Sym type = s.enclosingType();
            if (type != null) {
                s.archive().archive().find(type.entryPath()).ifPresent(e -> open(e, new Place.Original(s.line()), how));
            }
            return;
        }
        Optional<Entry> e = s.archive().archive().find(s.entryPath());
        if (e.isEmpty()) {
            missing(Symbols.shortName(s));
        } else {
            open(e.get(), s.kind().isResource() ? s.line() > 0 ? new Place.Line(s.line()) : null : new Place.Declaration(Target.of(s)), how);
        }
    }

    /**
     * Goes to a line of the source that a method or class was compiled from, such as the line of a call.
     *
     * @param line 0 when it isn't known; then to its declaration
     * @param name what to select on the line, or null
     */
    public void open(Sym s, int line, String name, EditorArea.How how) {
        Optional<Entry> e = line == 0 ? Optional.empty() : s.archive().archive().find(s.entryPath());
        if (e.isPresent()) {
            open(e.get(), new Place.Original(line, name), how);
        } else {
            open(s, how);
        }
    }

    private void open(Entry e, Place p, EditorArea.How how) {
        workbench.editors().open(e, p, how);
    }

    /** Opens a class by its name, rather from the application of the current file than from another one. */
    public void openClass(String internalName, Place place, EditorArea.How how) {
        Entry front = workbench.editors().current() == null ? null : EditorArea.fileOf(workbench.editors().current().input());
        Archive near = front == null ? null : front.archive();
        Workspace w = services.lens().workspace();
        later(() -> w.findClass(internalName, near).orElse(null), e -> {
            if (e == null) {
                missing(Signatures.javaName(internalName));
            } else {
                open(e, place, how);
            }
        });
    }

    /** Opens a file by its {@link EntryKey}, for bookmarks. */
    public void openKey(String key, Place place, EditorArea.How how) {
        List<Archive> roots = services.lens().workspace().roots();
        later(() -> EntryKey.find(roots, key), e -> {
            if (e == null) {
                services.messages().hint("Open " + EntryKey.archiveName(key) + " first; the file is in it");
            } else {
                open(e, place, how);
            }
        });
    }

    /**
     * Finds the class, method or field a command is about and goes on with it.
     *
     * @param none runs when there is no such name; while archives are being indexed a hint says that instead
     */
    public void symbol(Subject about, Consumer<Sym> then, Runnable none) {
        if (about.symbol() == null) {
            none.run();
            return;
        }
        services.later(TaskScheduler.Priority.NAVIGATE, about.symbol(), s -> {
            if (s != null) {
                then.accept(s);
            } else if (services.lens().workspace().isIndexing()) {
                services.messages().hint("Still indexing. Try again in a moment");
            } else {
                none.run();
            }
        }, error -> services.messages().error("Can't find out what this is: " + Messages.reason(error), error));
    }

    private void missing(String name) {
        services.messages().hint(name + " is not in the open archives");
    }

    private void later(Callable<Entry> find, Consumer<Entry> then) {
        services.later(TaskScheduler.Priority.NAVIGATE, find, then,
                error -> services.messages().error("Can't open it: " + Messages.reason(error), error));
    }
}
