package com.javalens.index.query;

import com.javalens.index.IndexedArchive;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

/**
 * Runs queries over many segments in parallel and merges the ranked results. Each query is
 * cancellable: the next keystroke cancels the previous search.
 */
public final class QueryEngine {
    private QueryEngine() {
    }

    /** A hit with its sort keys read once (names come from memory-mapped pools). */
    private record Ranked(SearchHit hit, String name, String archive) {
    }

    private static final Comparator<Ranked> RANK = Comparator
            .comparingInt((Ranked r) -> r.hit().score()).reversed()
            .thenComparingInt(r -> r.name().length())
            .thenComparing(Ranked::name, String.CASE_INSENSITIVE_ORDER)
            .thenComparing(Ranked::archive);

    public static SearchResult search(List<IndexedArchive> archives, Query q, SearchOptions opts, BooleanSupplier cancelled) {
        long t0 = System.nanoTime();
        if (q.isEmpty()) {
            return SearchResult.empty(q);
        }
        List<IndexedArchive> targets = archives.stream()
                .filter(opts::accepts)
                .toList();
        int[] totals = new int[targets.size()];
        List<List<SearchHit>> parts = (targets.size() > 4 ? java.util.stream.IntStream.range(0, targets.size()).parallel()
                : java.util.stream.IntStream.range(0, targets.size()))
                .mapToObj(i -> {
                    if (cancelled.getAsBoolean()) {
                        return List.<SearchHit>of();
                    }
                    SegmentSearcher s = new SegmentSearcher(targets.get(i), q, cancelled, opts);
                    List<SearchHit> hits = s.run();
                    totals[i] = s.total();
                    return hits;
                })
                .toList();
        if (cancelled.getAsBoolean()) {
            throw new CancellationException("query cancelled");
        }
        List<Ranked> all = new ArrayList<>();
        for (List<SearchHit> part : parts) {
            for (SearchHit h : part) {
                all.add(new Ranked(h, h.sym().name(), h.sym().archive().name()));
            }
        }
        int total = java.util.Arrays.stream(totals).sum();
        all.sort(RANK);
        List<SearchHit> top = new ArrayList<>(Math.min(all.size(), opts.limit()));
        for (int i = 0; i < all.size() && i < opts.limit(); i++) {
            top.add(all.get(i).hit());
        }
        top = List.copyOf(top);
        return new SearchResult(q, top, total, (System.nanoTime() - t0) / 1000);
    }
}
