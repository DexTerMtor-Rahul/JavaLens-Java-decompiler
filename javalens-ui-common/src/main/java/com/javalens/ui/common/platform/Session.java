package com.javalens.ui.common.platform;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/**
 * How JavaLens was left: open archives, layout and window. Kept in {@code session.json} beside the
 * settings, because it changes all the time and is of no use on another computer.
 */
public final class Session {
    /** Position of the window when it is not maximized. */
    public static final class Window {
        public double x;
        public double y;
        public double width;
        public double height;
        public boolean maximized = true;
    }

    /** An open file and where it was left; {@link com.javalens.ui.common.editor.Place.Left} as a file can hold it. */
    public static final class Tab {
        /** See {@link com.javalens.ui.common.editor.EntryKey}. */
        public String key;
        public String view;
        public int line;
        public int column;
        public int top;
        public double within;
        public boolean pinned;
        public boolean preview;
        /** In the second group. */
        public boolean beside;
        /** In front in its group. */
        public boolean selected;
    }

    /** What the file holds. */
    public static final class Data {
        public List<String> archives = new ArrayList<>();
        public List<Tab> tabs = new ArrayList<>();
        /** Percent of the width that the first of two groups takes. */
        public int split = 50;
        public Layout.State layout;
        public Window window;
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final Path file;
    private final Data last;
    private final Data now = new Data();
    private boolean ended;

    public Session(Path file) {
        this.file = file;
        this.last = read(file);
        now.archives = last.archives; // until something is opened, last time's archives and tabs stay
        now.tabs = last.tabs;
        now.split = last.split;
        now.layout = last.layout;
        now.window = last.window;
    }

    private static Data read(Path file) {
        try {
            if (Files.isRegularFile(file)) {
                Data d = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), Data.class);
                if (d != null) {
                    if (d.archives == null) {
                        d.archives = new ArrayList<>();
                    }
                    d.archives.removeIf(a -> a == null || a.isBlank());
                    if (d.tabs == null) {
                        d.tabs = new ArrayList<>();
                    }
                    d.tabs.removeIf(t -> t == null || t.key == null);
                    return d;
                }
            }
        } catch (IOException | RuntimeException e) {
            // Unreadable: start as if for the first time.
        }
        return new Data();
    }

    /** Layout and window of last time; null where there is none. */
    public Data last() {
        return last;
    }

    /** Archives of last time that are still there. */
    public List<Path> lastArchives() {
        List<Path> found = new ArrayList<>();
        for (String a : last.archives) {
            try {
                Path p = Path.of(a);
                if (Files.exists(p)) {
                    found.add(p);
                }
            } catch (java.nio.file.InvalidPathException e) {
                // edited by hand
            }
        }
        return found;
    }

    /** Remembers what is open. Nothing open keeps the archives of before, so they can be reopened. */
    public void setArchives(List<String> open) {
        if (!open.isEmpty()) {
            now.archives = new ArrayList<>(open);
        }
    }

    /** Remembers the open files. No archive open keeps those of before, as with the archives. */
    public void setTabs(List<Tab> open, int split) {
        now.tabs = new ArrayList<>(open);
        now.split = split;
    }

    public void setLayout(Layout.State s) {
        now.layout = s;
    }

    public void setWindow(Window w) {
        now.window = w;
    }

    /** Saves for the last time: closing the archives while the application ends must not make them forgotten. */
    public void end() {
        save();
        ended = true;
    }

    /** Writes the file as a whole, so a crash can't leave half of it. */
    public void save() {
        if (ended) {
            return;
        }
        try {
            Files.createDirectories(file.toAbsolutePath().getParent());
            Path part = file.resolveSibling(file.getFileName() + ".part");
            Files.writeString(part, GSON.toJson(now), StandardCharsets.UTF_8);
            Files.move(part, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            // The session is a convenience; the next save tries again.
        }
    }
}
