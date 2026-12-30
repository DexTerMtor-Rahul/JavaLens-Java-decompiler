package com.javalens.search;

/**
 * A compiled search pattern. Implementations are immutable and thread-safe,
 * so one instance is shared by all worker threads.
 */
public interface TextMatcher {

    /** Reports every match in {@code text}; stops as soon as the sink returns false. */
    void search(CharSequence text, MatchSink sink);

    /** The original pattern text for a pattern index (for display in results). */
    String pattern(int patternIndex);

    /** True if at least one pattern occurs in {@code text}. Stops at the first match. */
    default boolean containsAny(CharSequence text) {
        final boolean[] found = {false};
        search(text, (p, s, e) -> {
            found[0] = true;
            return false;
        });
        return found[0];
    }

    /**
     * Picks the fastest algorithm for the query:
     * <ul>
     *   <li>1 literal term  -> Boyer-Moore-Horspool (skips ahead, sub-linear on average)</li>
     *   <li>N literal terms -> Aho-Corasick (one pass finds all terms, linear time)</li>
     *   <li>regex           -> java.util.regex</li>
     * </ul>
     */
    static TextMatcher forQuery(SearchQuery q) {
        if (q.isRegex()) {
            return new RegexMatcher(q.terms(), q.isIgnoreCase());
        }
        if (q.terms().size() == 1) {
            return new Horspool(q.terms().get(0), q.isIgnoreCase());
        }
        return new AhoCorasick(q.terms(), q.isIgnoreCase());
    }
}
