package com.javalens.ui.common.platform;

import com.javalens.core.JavaLens;
import com.javalens.core.Settings;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * The user's settings, with one way to change them: a change is saved, reaches the engine and is
 * told to every part of the UI that shows it. So it doesn't matter where something is switched, in
 * the settings, a menu or with a key. UI thread only.
 */
public final class Preferences {
    private final JavaLens lens;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();

    public Preferences(JavaLens lens) {
        this.lens = lens;
    }

    /** For reading. */
    public Settings get() {
        return lens.settings();
    }

    public void change(Consumer<Settings> change) {
        change.accept(get());
        lens.applySettings();
        lens.saveSettings();
        listeners.forEach(Runnable::run);
    }

    /** Calls {@code r} after every change, whatever it was. */
    public void onChange(Runnable r) {
        listeners.add(r);
    }

    /**
     * Calls {@code then} each time a value is another one than before.
     *
     * @param value reads it; a list or map has to be copied, or a change in it goes unnoticed
     */
    public <T> void follow(Function<Settings, T> value, Consumer<? super T> then) {
        Object[] last = {value.apply(get())};
        listeners.add(() -> {
            T now = value.apply(get());
            if (!Objects.equals(last[0], now)) {
                last[0] = now;
                then.accept(now);
            }
        });
    }
}
