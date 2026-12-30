package com.javalens.core;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Bookmarked lines, kept in {@code ~/.javalens/bookmarks.json} so they survive restarts. A
 * bookmark is keyed by its file ({@code archive location + "!/" + entry path}, the same key the
 * editor tabs use) and source line; bookmarks of archives that are not open stay listed and become
 * usable again when the archive is reopened.
 */
public final class BookmarkStore {

    /** A bookmarked source line. {@code text} is the line's text, for the list. */
    public record Bookmark(String key, String title, int line, String text) {
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private final Path file;
    private final List<Bookmark> bookmarks = new CopyOnWriteArrayList<>();
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();

    public BookmarkStore(Path file) {
        this.file = file;
        load();
    }

    private void load() {
        if (file == null || !Files.isRegularFile(file)) {
            return;
        }
        try {
            List<Bookmark> read = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8),
                    new TypeToken<List<Bookmark>>() { }.getType());
            if (read != null) {
                read.stream().filter(b -> b != null && b.key() != null && b.line() > 0).forEach(bookmarks::add);
            }
        } catch (IOException | RuntimeException e) {
            // unreadable bookmarks: start empty
        }
    }

    private void save() {
        if (file == null) {
            return;
        }
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, GSON.toJson(new ArrayList<>(bookmarks)), StandardCharsets.UTF_8);
        } catch (IOException e) {
            // best effort
        }
    }

    public List<Bookmark> all() {
        return List.copyOf(bookmarks);
    }

    public boolean contains(String key, int line) {
        for (Bookmark b : bookmarks) {
            if (b.line() == line && b.key().equals(key)) {
                return true;
            }
        }
        return false;
    }

    /** Lines bookmarked in one file. */
    public List<Integer> lines(String key) {
        List<Integer> out = new ArrayList<>();
        for (Bookmark b : bookmarks) {
            if (b.key().equals(key)) {
                out.add(b.line());
            }
        }
        return out;
    }

    /** Adds or removes the bookmark on {@code key:line}; returns true when added. */
    public boolean toggle(String key, String title, int line, String text) {
        for (Bookmark b : bookmarks) {
            if (b.line() == line && b.key().equals(key)) {
                bookmarks.remove(b);
                changed();
                return false;
            }
        }
        bookmarks.add(new Bookmark(key, title, line, text == null ? "" : text.strip()));
        changed();
        return true;
    }

    public void remove(Bookmark b) {
        if (bookmarks.remove(b)) {
            changed();
        }
    }

    /** Removes all; returns them so that it can be undone with {@link #addAll}. */
    public List<Bookmark> clear() {
        List<Bookmark> before = all();
        bookmarks.clear();
        if (!before.isEmpty()) {
            changed();
        }
        return before;
    }

    public void addAll(List<Bookmark> list) {
        boolean added = false;
        for (Bookmark b : list) {
            if (!contains(b.key(), b.line())) {
                bookmarks.add(b);
                added = true;
            }
        }
        if (added) {
            changed();
        }
    }

    /** Runs {@code r} after every change (on the thread that made it). */
    public void addListener(Runnable r) {
        listeners.add(r);
    }

    private void changed() {
        save();
        listeners.forEach(Runnable::run);
    }
}
