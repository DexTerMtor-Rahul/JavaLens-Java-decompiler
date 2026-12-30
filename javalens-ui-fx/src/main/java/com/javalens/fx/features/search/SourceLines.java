package com.javalens.fx.features.search;

import com.javalens.core.TaskScheduler.Priority;
import com.javalens.core.UsageService;
import com.javalens.ui.common.platform.Services;
import com.javalens.ui.common.search.Found;
import javafx.animation.PauseTransition;
import javafx.util.Duration;

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.Set;

/**
 * Fetches the line of the source for results that only know their class file. Each needs its class
 * decompiled, so only rows that are on the screen ask for it, the last ones first.
 */
final class SourceLines {
    private static final int AT_ONCE = 2;
    /** More rows than this are on no screen; those that were scrolled past can wait until they are back. */
    private static final int MOST = 60;
    private static final int TELL_MS = 80;

    private final Services services;
    private final UsageService usages;
    private final Deque<Found> wanted = new ArrayDeque<>();
    private final Set<Found> asked = Collections.newSetFromMap(new IdentityHashMap<>());
    private final PauseTransition tell = new PauseTransition(Duration.millis(TELL_MS));
    private int running;

    /** @param refresh draws the rows again */
    SourceLines(Desk desk, Runnable refresh) {
        services = desk.services;
        usages = desk.lens.usages();
        tell.setOnFinished(e -> refresh.run());
    }

    void want(Found f) {
        if (!f.wantsSource() || !asked.add(f)) {
            return;
        }
        wanted.addFirst(f);
        if (wanted.size() > MOST) {
            asked.remove(wanted.removeLast());
        }
        next();
    }

    /** Other results are shown now. */
    void forget() {
        asked.removeAll(wanted);
        wanted.clear();
    }

    private void next() {
        while (running < AT_ONCE && !wanted.isEmpty()) {
            Found f = wanted.removeFirst();
            running++;
            services.later(Priority.SEARCH, () -> {
                f.findSource(usages);
                return f;
            }, x -> done(), error -> done()); // without its source the row goes on saying what it said
        }
    }

    private void done() {
        running--;
        if (tell.getStatus() != javafx.animation.Animation.Status.RUNNING) {
            tell.playFromStart();
        }
        next();
    }
}
