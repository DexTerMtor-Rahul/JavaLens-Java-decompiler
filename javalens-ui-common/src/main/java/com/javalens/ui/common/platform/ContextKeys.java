package com.javalens.ui.common.platform;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

/** What is active now. Features set the keys; commands ask them. UI thread only. */
public final class ContextKeys {
    private final Set<ContextKey> on = EnumSet.noneOf(ContextKey.class);
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();

    public void set(ContextKey k, boolean value) {
        if (value ? on.add(k) : on.remove(k)) {
            listeners.forEach(Runnable::run);
        }
    }

    public boolean is(ContextKey k) {
        return on.contains(k);
    }

    /** Why the first missing key stops a command, or null when none is missing. */
    public String missing(List<ContextKey> needed) {
        for (ContextKey k : needed) {
            if (!on.contains(k)) {
                return k.reason();
            }
        }
        return null;
    }

    public void onChange(Runnable r) {
        listeners.add(r);
    }
}
