package com.javalens.decompiler;

import com.javalens.api.decompile.ClassRequest;
import com.javalens.api.decompile.DecompileResult;
import com.javalens.api.decompile.DecompilerEngine;
import net.openhft.hashing.LongHashFunction;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

/**
 * Decompiles classes with a time budget per engine and automatic fallback: when the preferred
 * engine throws or runs out of time, the next engine in the chain is tried, ending with the
 * bytecode view, which cannot fail. Engines run on a dedicated pool, so a misbehaving engine never
 * blocks the caller beyond its budget.
 *
 * <p>Java can't stop a thread that doesn't listen, so an engine may go on with a very large class
 * after its time is over. Such a run doesn't count as a worker, and an engine with several of them
 * gets no more classes until one has ended: they take a processor and much memory each.
 */
public final class DecompileService implements AutoCloseable {

    /** The result plus how it was obtained. */
    public record Outcome(DecompileResult result, DecompilerEngine engine, boolean fromCache, List<String> failures) {
        /** True when the preferred engine failed and another one produced the output. */
        public boolean fellBack() {
            return !failures.isEmpty();
        }
    }

    /** No engine could read a class. */
    public static final class NoEngineException extends IllegalStateException {
        private static final long serialVersionUID = 1L;
        private final transient List<String> failures;

        NoEngineException(String internalName, List<String> failures) {
            super("Every engine failed for " + internalName + ": " + failures);
            this.failures = List.copyOf(failures);
        }

        /** What went wrong in each engine, the preferred one first. */
        public List<String> failures() {
            return failures;
        }
    }

    private final EngineRegistry registry;
    private final DecompileCache cache;
    private static final int MOST_STUCK = 2;
    /** Bytes of a class that may really need more time than an engine gets. */
    private static final int LARGE = 64 * 1024;
    private static final long LOOK_NANOS = TimeUnit.MILLISECONDS.toNanos(200);

    private final ThreadPoolExecutor pool;
    private final int workers;
    /** Runs that go on although nobody waits for them any more. */
    private final List<Run> stuck = new ArrayList<>();
    private volatile long budgetMillis;

    public DecompileService(EngineRegistry registry, DecompileCache cache, long budgetMillis, int threads) {
        this.registry = registry;
        this.cache = cache;
        this.budgetMillis = budgetMillis;
        AtomicInteger n = new AtomicInteger();
        ThreadFactory tf = r -> {
            Thread t = new Thread(r, "javalens-decompile-" + n.incrementAndGet());
            t.setDaemon(true);
            t.setPriority(Thread.NORM_PRIORITY - 1);
            return t;
        };
        this.workers = Math.max(1, threads);
        this.pool = new ThreadPoolExecutor(workers, workers, 0, TimeUnit.MILLISECONDS, new LinkedBlockingQueue<>(), tf);
    }

    public DecompileService(EngineRegistry registry, DecompileCache cache) {
        this(registry, cache, 5000, Math.max(2, Runtime.getRuntime().availableProcessors() / 2));
    }

    public EngineRegistry registry() {
        return registry;
    }

    public DecompileCache cache() {
        return cache;
    }

    public void setBudgetMillis(long ms) {
        this.budgetMillis = ms;
    }

    /** Decompiles with {@code engineId} first and falls back through the chain on failure. */
    public Outcome decompile(ClassRequest request, String engineId) {
        return decompile(request, engineId, 0, () -> false);
    }

    /**
     * The same when the user asks for this class once more.
     *
     * @param patienceMillis more than 0 to run engines that have failed on the class before, each for at least this long
     * @param stop           looked at now and then; true ends the wait with a {@link CancellationException}
     */
    public Outcome decompile(ClassRequest request, String engineId, long patienceMillis, BooleanSupplier stop) {
        boolean again = patienceMillis > 0;
        List<String> failures = new ArrayList<>();
        for (DecompilerEngine e : registry.chain(engineId)) {
            String key = cacheKey(request, e);
            DecompileResult cached = cache.get(key);
            if (cached != null) {
                return new Outcome(cached, e, true, failures);
            }
            if (!again && isStuck(e)) {
                failures.add(e.displayName() + " is still busy with other large classes"); // may be over the next time
                continue;
            }
            long budget = Math.max(budgetMillis, patienceMillis);
            String known = again ? null : cache.failure(key, budget);
            if (known != null) {
                failures.add(known); // failed on this class before: don't wait out the budget again
                continue;
            }
            try {
                DecompileResult r = runWithBudget(e, request, budget, stop);
                cache.put(key, r);
                return new Outcome(r, e, false, failures);
            } catch (CancellationException ex) {
                throw ex; // says nothing about the engine
            } catch (TimeoutException ex) {
                String why = e.displayName() + " timed out after " + budget + " ms";
                failures.add(why);
                // For a small class it was the computer that was busy; the next start deserves a new try.
                cache.putFailure(key, why, budget, request.bytes().length >= LARGE);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Decompiling " + request.internalName() + " was cancelled", ex);
            } catch (Exception ex) {
                Throwable c = ex instanceof ExecutionException && ex.getCause() != null ? ex.getCause() : ex;
                String why = e.displayName() + " failed: " + c.getClass().getSimpleName()
                        + (c.getMessage() == null ? "" : " – " + c.getMessage());
                failures.add(why);
                // An engine bug is the same next time; an I/O problem may not be: remember it for this session only.
                if (!(c instanceof java.io.IOException) && !(c instanceof InterruptedException)) {
                    cache.putFailure(key, why, Long.MAX_VALUE, false);
                }
            }
        }
        throw new NoEngineException(request.internalName(), failures);
    }

    /** Decompiles with exactly one engine (no fallback); used by the compare view. */
    public Outcome decompileWith(ClassRequest request, String engineId) throws Exception {
        return decompileWith(request, engineId, 0, () -> false);
    }

    /**
     * The same with patience.
     *
     * @param patienceMillis more than 0 to try again when it has failed before, for at least this long
     * @param stop           true ends the wait with a {@link CancellationException}
     * @throws TimeoutException when the engine needs more time than it gets
     */
    public Outcome decompileWith(ClassRequest request, String engineId, long patienceMillis, BooleanSupplier stop) throws Exception {
        DecompilerEngine e = registry.byId(engineId).orElseThrow(() -> new IllegalArgumentException("No engine " + engineId));
        String key = cacheKey(request, e);
        DecompileResult cached = cache.get(key);
        if (cached != null) {
            return new Outcome(cached, e, true, List.of());
        }
        long budget = Math.max(budgetMillis, patienceMillis);
        try {
            DecompileResult r = runWithBudget(e, request, budget, stop);
            cache.put(key, r);
            return new Outcome(r, e, false, List.of());
        } catch (TimeoutException ex) {
            throw new TimeoutException(e.displayName() + " timed out after " + budget + " ms");
        }
    }

    /**
     * Runs {@code e} with the time budget counted from when the engine starts, not from when the
     * request was queued: when many classes are asked for at once (Find in Files), a request
     * waiting behind others must not time out before it even ran.
     */
    private DecompileResult runWithBudget(DecompilerEngine e, ClassRequest request, long budgetMillis, BooleanSupplier stop) throws Exception {
        long submitted = System.nanoTime();
        Run run = new Run(e, request);
        Future<DecompileResult> f = pool.submit(run);
        long budget = TimeUnit.MILLISECONDS.toNanos(budgetMillis);
        // A queue that never moves (every worker stuck) must not block the caller forever.
        long queueLimit = submitted + Math.max(TimeUnit.SECONDS.toNanos(120), budget * 20);
        try {
            while (true) {
                if (stop.getAsBoolean()) {
                    giveUp(f, run);
                    throw new CancellationException("Stopped by the user");
                }
                long s = run.started;
                long now = System.nanoTime();
                long wait = s == 0 ? Math.min(budget, queueLimit - now) : s + budget - now;
                if (wait <= 0) {
                    throw new TimeoutException(s == 0 ? "still queued" : "over budget");
                }
                try {
                    DecompileResult r = f.get(Math.min(wait, LOOK_NANOS), TimeUnit.NANOSECONDS);
                    long s2 = run.started;
                    return r.withMillis((System.nanoTime() - (s2 == 0 ? submitted : s2)) / 1_000_000);
                } catch (TimeoutException again) {
                    // loop: re-check whether it was stopped, has started, and how long it has run
                }
            }
        } catch (TimeoutException ex) {
            giveUp(f, run);
            throw ex;
        } catch (InterruptedException ex) {
            giveUp(f, run);
            Thread.currentThread().interrupt();
            throw ex;
        }
    }

    /** One engine at work on one class. */
    private final class Run implements Callable<DecompileResult> {
        final DecompilerEngine engine;
        final ClassRequest request;
        volatile long started;
        boolean ended;

        Run(DecompilerEngine engine, ClassRequest request) {
            this.engine = engine;
            this.request = request;
        }

        @Override
        public DecompileResult call() throws Exception {
            started = System.nanoTime();
            try {
                return engine.decompile(request);
            } finally {
                ended(this);
            }
        }
    }

    private void giveUp(Future<?> f, Run run) {
        f.cancel(true);
        synchronized (stuck) {
            if (run.started != 0 && !run.ended) {
                stuck.add(run);
                resize();
            }
        }
    }

    private void ended(Run run) {
        synchronized (stuck) {
            run.ended = true;
            if (stuck.remove(run)) {
                resize();
            }
        }
    }

    /** As many threads as there are workers, and one more for each run that goes on by itself. */
    private void resize() {
        int size = workers + stuck.size();
        if (size > pool.getMaximumPoolSize()) {
            pool.setMaximumPoolSize(size);
            pool.setCorePoolSize(size);
        } else {
            pool.setCorePoolSize(size);
            pool.setMaximumPoolSize(size);
        }
    }

    private boolean isStuck(DecompilerEngine e) {
        synchronized (stuck) {
            return stuck.stream().filter(r -> r.engine == e).count() >= MOST_STUCK;
        }
    }

    /** Hash of the class bytes (outer and inner), engine id, version and options. */
    public static String cacheKey(ClassRequest request, DecompilerEngine e) {
        LongHashFunction h = LongHashFunction.xx();
        long x = h.hashBytes(request.bytes());
        Map<String, byte[]> inner = new TreeMap<>(request.innerClasses());
        for (Map.Entry<String, byte[]> en : inner.entrySet()) {
            x = x * 31 + h.hashBytes(en.getValue());
        }
        String meta = e.id() + "|" + e.version() + "|" + new TreeMap<>(request.options());
        x = x * 31 + h.hashBytes(meta.getBytes(StandardCharsets.UTF_8));
        String hex = Long.toHexString(x);
        return "0".repeat(16 - hex.length()) + hex + "-" + e.id();
    }

    @Override
    public void close() {
        pool.shutdownNow();
    }
}
