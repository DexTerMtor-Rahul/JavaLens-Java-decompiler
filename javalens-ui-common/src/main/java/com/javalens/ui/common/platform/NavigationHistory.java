package com.javalens.ui.common.platform;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;

/** Places the user has been to, for Back and Forward. UI thread only. */
public final class NavigationHistory<T> {
    private static final int LIMIT = 100;

    private final Deque<T> back = new ArrayDeque<>();
    private final Deque<T> forward = new ArrayDeque<>();
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private T current;

    /** The user is at a new place; the one before can be gone back to. */
    public void visit(T place) {
        if (current != null && !current.equals(place)) {
            back.push(current);
            forward.clear();
            while (back.size() > LIMIT) {
                back.removeLast();
            }
        }
        current = place;
        changed();
    }

    /** The user moved a little at the same place, for example to another line: Back returns there. */
    public void moved(T place) {
        if (current != null) {
            current = place;
        }
    }

    public T current() {
        return current;
    }

    public boolean canGoBack() {
        return !back.isEmpty();
    }

    public boolean canGoForward() {
        return !forward.isEmpty();
    }

    /** The place before, which is now the current one; null when there is none. */
    public T back() {
        return step(back, forward);
    }

    public T forward() {
        return step(forward, back);
    }

    private T step(Deque<T> from, Deque<T> to) {
        if (from.isEmpty()) {
            return null;
        }
        if (current != null) {
            to.push(current);
        }
        current = from.pop();
        changed();
        return current;
    }

    /** Forgets places that no longer exist, for example in a closed archive. */
    public void forget(Predicate<T> gone) {
        back.removeIf(gone);
        forward.removeIf(gone);
        if (current != null && gone.test(current)) {
            current = null;
        }
        changed();
    }

    public void onChange(Runnable r) {
        listeners.add(r);
    }

    private void changed() {
        listeners.forEach(Runnable::run);
    }
}
