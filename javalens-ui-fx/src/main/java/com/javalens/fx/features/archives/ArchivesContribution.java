package com.javalens.fx.features.archives;

import com.javalens.api.vfs.Archive;
import com.javalens.fx.components.StatusBar;
import com.javalens.fx.components.Texts;
import com.javalens.fx.workbench.Contribution;
import com.javalens.fx.workbench.Workbench;
import com.javalens.ui.common.platform.Command;
import com.javalens.ui.common.platform.Command.Menu;
import com.javalens.ui.common.platform.ContextKey;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Open, recent, close and index archives; the Welcome page. */
public final class ArchivesContribution implements Contribution {
    private static final int RECENT_IN_MENU = 15;

    private Archives archives;

    @Override
    public void contribute(Workbench w) {
        archives = new Archives(w);
        List<Path> last = w.services().session().lastArchives();
        w.services().commands().add(
                Command.of("open", "Open File…", archives::askForFiles).icon("open").in(Menu.FILE, 0, 1),
                Command.of("openFolder", "Open Folder…", archives::askForFolder).icon("folder").in(Menu.FILE, 0, 2),
                Command.menu("openRecent", "Open Recent", this::recent).icon("history").in(Menu.FILE, 0, 3).needs(ContextKey.RECENT_ARCHIVE),
                Command.of("openLast", "Reopen Last Session", () -> archives.reopen(last)).in(Menu.FILE, 0, 4)
                        .blockedWhen(() -> last.isEmpty() ? "There is no earlier session" : null),
                Command.of("openJdk", "Browse JDK Runtime", archives::openJdk).icon("globe").in(Menu.FILE, 0, 5),
                Command.menu("closeArchive", "Close Archive", this::closing).in(Menu.FILE, 30, 1).needs(ContextKey.ARCHIVE_OPEN),
                Command.of("rebuildIndex", "Rebuild Indexes…", archives::askToRebuild).icon("refresh").in(Menu.TOOLS, 30, 1).needs(ContextKey.ARCHIVE_OPEN),
                Command.of("stopIndex", "Stop Indexing", archives::stopIndexing).in(Menu.TOOLS, 30, 2).needs(ContextKey.INDEXING),
                Command.of("continueIndex", "Continue Indexing", archives::continueIndexing).in(Menu.TOOLS, 30, 3).needs(ContextKey.INDEX_INCOMPLETE));
        w.setOnFiles(archives::open);
        w.setStartPage(() -> new StartPage(w, archives, last));

        StatusBar.Segment count = StatusBar.Segment.text("", "Classes that searches can find");
        Runnable show = () -> count.setText(archives.index().classCount() == 0 ? "" : Texts.count(archives.index().classCount(), "class", "classes"),
                "Classes that searches can find, with " + Texts.count(archives.index().symbolCount(), "name", "names") + " of members, files and strings");
        archives.onChange(show);
        show.run();
        w.addStatus(count);
    }

    private List<Command> recent() {
        List<Command> items = new ArrayList<>();
        for (Path p : archives.recent(RECENT_IN_MENU)) {
            String folder = p.getParent() == null ? "" : "  –  " + p.getParent();
            items.add(Command.of("openRecent." + p, (p.getFileName() == null ? p : p.getFileName()) + folder, () -> archives.open(List.of(p))));
        }
        return items;
    }

    private List<Command> closing() {
        List<Command> items = new ArrayList<>();
        List<Archive> roots = List.copyOf(archives.roots());
        for (Archive a : roots) {
            items.add(Command.of("closeArchive." + a.location(), a.name(), () -> archives.close(a)));
        }
        if (roots.size() > 1) {
            items.add(Command.of("closeArchive.all", "All Archives", () -> roots.forEach(archives::close)));
        }
        return items;
    }
}
