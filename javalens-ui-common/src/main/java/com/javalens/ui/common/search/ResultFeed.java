package com.javalens.ui.common.search;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Carries results from the threads that find them to the UI thread. Whatever was added before
 * {@link #end} is in the results when they end.
 */
final class ResultFeed {
    /** Often enough to look alive, seldom enough to leave the UI thread its time. */
    private static final int PAUSE_MS = 60;
    /** Added in one go; the rest follows after the UI thread had a look at its events. */
    private static final int PORTION = 3000;

    private final Results to;
    private final Executor ui;
    private final Queue<Found> found = new ConcurrentLinkedQueue<>();
    private final AtomicBoolean told = new AtomicBoolean();
    private volatile boolean stopped;
    private volatile double fraction = -1;
    private volatile String progress = "";
    private volatile Consumer<Results> ending;

    ResultFeed(Results to, Executor ui) {
        this.to = to;
        this.ui = ui;
        to.onStop(() -> stopped = true);
    }

    /** The user wants no more; the search looks at this now and then. */
    boolean isStopped() {
        return stopped;
    }

    void add(Collection<Found> more) {
        if (!more.isEmpty()) {
            found.addAll(more);
            tell();
        }
    }

    void progress(int done, int total, String text) {
        fraction = total <= 0 ? -1 : (double) done / total;
        progress = text;
        tell();
    }

    private void tell() {
        if (told.compareAndSet(false, true)) {
            CompletableFuture.delayedExecutor(PAUSE_MS, TimeUnit.MILLISECONDS, ui).execute(this::arrive);
        }
    }

    private void arrive() {
        told.set(false);
        if (to.isRunning()) {
            to.fraction = fraction;
            to.progress = progress;
            move();
            to.changed();
        }
    }

    private void move() {
        List<Found> portion = new ArrayList<>();
        for (Found f; portion.size() < PORTION && (f = found.poll()) != null; ) {
            portion.add(f);
        }
        to.tree().add(portion);
    }

    /** The search is over; {@code finish} says how. */
    void end(Results.State state, Consumer<Results> finish) {
        ending = r -> {
            r.state = state;
            finish.accept(r);
        };
        ui.execute(this::finish);
    }

    private void finish() {
        move();
        if (found.isEmpty()) {
            ending.accept(to);
            to.changed();
        } else {
            to.changed();
            ui.execute(this::finish);
        }
    }
}
