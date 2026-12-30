package com.javalens.ui.common.platform;

import com.javalens.core.BookmarkStore;
import com.javalens.core.JavaLens;
import com.javalens.core.TaskScheduler.Priority;

import java.util.LinkedHashMap;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;

/**
 * What every part of a desktop UI works with. It is passed to constructors; nothing looks it up.
 *
 * @param lens        the engine: workspace, decompilers, searches
 * @param preferences the settings, and the only way to change them
 * @param ui          runs something later on the UI thread
 */
public record Services(JavaLens lens, Preferences preferences, Executor ui, ContextKeys context, Commands commands, Keybindings keys, Layout layout,
                       Session session, Tasks tasks, Messages messages, BookmarkStore bookmarks) {

    public static Services of(JavaLens lens, Executor ui) {
        ContextKeys context = new ContextKeys();
        Session session = new Session(lens.home().root().resolve("session.json"));
        Preferences preferences = new Preferences(lens);
        Keybindings keys = new Keybindings(Keybindings.Preset.of(lens.settings().keymap), lens.settings().ownKeys);
        preferences.follow(s -> s.keymap, k -> keys.use(Keybindings.Preset.of(k), preferences.get().ownKeys));
        preferences.follow(s -> new LinkedHashMap<>(s.ownKeys), own -> keys.use(keys.preset(), own));
        return new Services(lens, preferences, ui, context, new Commands(context), keys, new Layout(session.last().layout),
                session, new Tasks(lens.scheduler(), ui), new Messages(ui), new BookmarkStore(lens.home().bookmarksFile()));
    }

    /**
     * Works in the background and goes on with the result on the UI thread. While JavaLens closes
     * nothing begins any more, and a click or event that comes too late is no failure.
     */
    public <T> void later(Priority p, Callable<T> work, Consumer<? super T> then, Consumer<Throwable> failed) {
        CompletableFuture<T> f;
        try {
            f = lens.scheduler().submit(p, work);
        } catch (RejectedExecutionException e) {
            return;
        }
        f.whenComplete((r, error) -> ui.execute(() -> {
            if (error != null) {
                failed.accept(error);
            } else {
                then.accept(r);
            }
        }));
    }
}
