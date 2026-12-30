package com.javalens.search;

import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.LongAdder;

/** Counters for one search run. Thread-safe. */
public final class SearchStats {

    final LongAdder entriesScanned = new LongAdder();
    final LongAdder classesSeen = new LongAdder();
    final LongAdder classesSkippedByPrefilter = new LongAdder();
    final LongAdder classesDecompiled = new LongAdder();
    final LongAdder hits = new LongAdder();
    final Queue<String> errors = new ConcurrentLinkedQueue<>();
    volatile long elapsedMillis;

    public long entriesScanned() { return entriesScanned.sum(); }
    public long classesSeen() { return classesSeen.sum(); }
    /** Classes rejected by the constant-pool pre-filter, i.e. never decompiled. */
    public long classesSkippedByPrefilter() { return classesSkippedByPrefilter.sum(); }
    /** Classes decompiled (or served from the decompile cache). */
    public long classesDecompiled() { return classesDecompiled.sum(); }
    public long hits() { return hits.sum(); }
    /** Per-entry failures (corrupt class, decompiler exception...). The search continues past them. */
    public Queue<String> errors() { return errors; }
    public long elapsedMillis() { return elapsedMillis; }

    @Override
    public String toString() {
        return "entries=" + entriesScanned() + ", classes=" + classesSeen()
                + ", skippedByPrefilter=" + classesSkippedByPrefilter()
                + ", decompiled=" + classesDecompiled() + ", hits=" + hits()
                + ", errors=" + errors.size() + ", time=" + elapsedMillis + "ms";
    }
}
