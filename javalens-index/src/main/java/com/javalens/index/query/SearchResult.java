package com.javalens.index.query;

import java.util.List;

/**
 * Results of one query.
 *
 * @param query  the parsed query
 * @param hits   best hits, ranked
 * @param total  number of matches found (may exceed {@code hits.size()})
 * @param micros time spent
 */
public record SearchResult(Query query, List<SearchHit> hits, int total, long micros) {

    public static SearchResult empty(Query q) {
        return new SearchResult(q, List.of(), 0, 0);
    }

    public double millis() {
        return micros / 1000.0;
    }
}
