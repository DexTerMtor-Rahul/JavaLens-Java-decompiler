package com.javalens.ui.common.platform;

import com.javalens.core.TaskScheduler;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;

/** Work in the background that the user can see and stop. May be used from any thread. */
public final class Tasks {
    /** One piece of work: its name, how far it is, and a way to stop it. */
    public static final class Task {
        private final String name;
        private final Runnable stop;
        private final Tasks owner;
        private volatile double fraction = -1;
        private volatile String detail = "";
        private volatile boolean stopped;

        private Task(String name, Runnable stop, Tasks owner) {
            this.name = name;
            this.stop = stop;
            this.owner = owner;
        }

        public String name() {
            return name;
        }

        /** 0 to 1, or -1 when it is not known. */
        public double fraction() {
            return fraction;
        }

        /** For example "1,204 of 3,010 classes". */
        public String detail() {
            return detail;
        }

        public void report(long done, long total, String detail) {
            fraction = total <= 0 ? -1 : Math.max(0, Math.min(1, (double) done / total));
            this.detail = detail == null ? "" : detail;
            owner.changed();
        }

        public boolean canStop() {
            return stop != null;
        }

        public void stop() {
            if (stop != null && !stopped) {
                stopped = true;
                stop.run();
                owner.changed();
            }
        }

        public boolean isStopped() {
            return stopped;
        }

        /** The work has ended, in whatever way. */
        public void end() {
            if (owner.running.remove(this)) {
                owner.changed();
            }
        }
    }

    /** Work that reports how far it is and looks now and then whether it was stopped. */
    public interface Work<T> {
        T run(Task task) throws Exception;
    }

    private final List<Task> running = new CopyOnWriteArrayList<>();
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private final AtomicBoolean told = new AtomicBoolean();
    private final TaskScheduler scheduler;
    private final Executor ui;

    /** @param ui runs something on the UI thread */
    public Tasks(TaskScheduler scheduler, Executor ui) {
        this.scheduler = scheduler;
        this.ui = ui;
    }

    /** Shows work that runs elsewhere. {@code stop} is null when it can't be stopped. */
    public Task start(String name, Runnable stop) {
        Task t = new Task(name, stop, this);
        running.add(t);
        changed();
        return t;
    }

    /** Runs work in the background and shows it until it ends. Stopping cancels the result, and cancelling the result stops the work. */
    public <T> CompletableFuture<T> run(String name, TaskScheduler.Priority priority, Work<T> work) {
        CompletableFuture<T> result = new CompletableFuture<>();
        Task t = start(name, () -> result.cancel(false));
        result.whenComplete((r, e) -> {
            if (result.isCancelled()) {
                t.stop();
            }
        });
        Runnable body = () -> {
            try {
                T r = t.isStopped() ? null : work.run(t);
                if (t.isStopped()) {
                    result.cancel(false); // it noticed the stop before the result was cancelled
                } else {
                    result.complete(r);
                }
            } catch (Throwable e) {
                result.completeExceptionally(e);
            } finally {
                t.end();
            }
        };
        try {
            scheduler.run(priority, body);
        } catch (RejectedExecutionException e) {
            t.end(); // JavaLens is closing
            result.cancel(false);
        }
        return result;
    }

    /** What runs now, oldest first. */
    public List<Task> running() {
        return List.copyOf(running);
    }

    /** Called on the UI thread; many reports in a row arrive as one. */
    public void onChange(Runnable r) {
        listeners.add(r);
    }

    private void changed() {
        if (told.compareAndSet(false, true)) {
            ui.execute(() -> {
                told.set(false);
                listeners.forEach(Runnable::run);
            });
        }
    }
}
