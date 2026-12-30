package com.javalens.search;

/** Receives matches from a {@link TextMatcher}. Return {@code false} to stop the search early. */
@FunctionalInterface
public interface MatchSink {
    /**
     * @param patternIndex index of the pattern that matched (0 for single-pattern matchers)
     * @param start        offset of the first matched char (inclusive)
     * @param end          offset after the last matched char (exclusive)
     */
    boolean onMatch(int patternIndex, int start, int end);
}
