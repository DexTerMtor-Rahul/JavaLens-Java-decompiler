package com.javalens.core;

import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.PriorityBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * One priority scheduler for background work so the UI thread never does I/O. Order: decompile
 * the open tab, then answer a search, then index, then pre-warm neighbours.
 */
public final class TaskScheduler implements AutoCloseable {

    public enum Priority { DECOMPILE, SEARCH, NAVIGATE, INDEX, PREWARM }

    private final ThreadPoolExecutor executor;
    private final AtomicLong seq = new AtomicLong();

    public TaskScheduler(int threads) {
        AtomicInteger n = new AtomicInteger();
        this.executor = new ThreadPoolExecutor(threads, threads, 30, TimeUnit.SECONDS, new PriorityBlockingQueue<>(),
                r -> {
                    Thread t = new Thread(r, "javalens-task-" + n.incrementAndGet());
                    t.setDaemon(true);
                    return t;
                });
        executor.allowCoreThreadTimeOut(true);
    }

    public TaskScheduler() {
        this(Math.max(3, Runtime.getRuntime().availableProcessors() / 2));
    }

    public <T> CompletableFuture<T> submit(Priority p, Callable<T> work) {
        CompletableFuture<T> cf = new CompletableFuture<>();
        executor.execute(new Task(p, seq.incrementAndGet(), () -> {
            if (cf.isCancelled()) {
                return;
            }
            try {
                cf.complete(work.call());
            } catch (Throwable t) {
                cf.completeExceptionally(t);
            }
        }));
        return cf;
    }

    public CompletableFuture<Void> run(Priority p, Runnable work) {
        return submit(p, () -> {
            work.run();
            return null;
        });
    }

    @Override
    public void close() {
        executor.shutdownNow();
    }

    private record Task(Priority priority, long seq, Runnable body) implements Runnable, Comparable<Task> {
        @Override
        public void run() {
            body.run();
        }

        @Override
        public int compareTo(Task o) {
            int c = Integer.compare(priority.ordinal(), o.priority.ordinal());
            return c != 0 ? c : Long.compare(seq, o.seq);
        }
    }
}
