package com.javalens.ui.common.text;

import java.util.Arrays;
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Find in the open file: all matches, which of them is the current one, and where the next search
 * starts. A search that is still being typed starts where the current match starts, not where it
 * ends; otherwise one more letter would skip the match under the caret.
 */
public final class TextFinder {
    /** More matches than this are not marked. */
    public static final int LIMIT = 5000;
    private static final Matches NONE = new Matches(new int[0], new int[0], false);

    /** What to look for. */
    public record Query(String text, boolean matchCase, boolean wholeWord, boolean regex) {
        /** @throws PatternSyntaxException when {@code regex} is on and the text isn't one */
        public Pattern pattern() {
            String body = regex ? text : Pattern.quote(text);
            if (wholeWord) {
                body = "(?<![\\p{L}\\p{N}_$])(?:" + body + ")(?![\\p{L}\\p{N}_$])";
            }
            return Pattern.compile(body, matchCase ? 0 : Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
        }
    }

    /**
     * Matches in order.
     *
     * @param cut there are more than {@link #LIMIT}
     */
    public record Matches(int[] starts, int[] ends, boolean cut) {
        public int size() {
            return starts.length;
        }

        /** The first match at or after an offset, or the last one before it; -1 without matches. Goes round at the ends. */
        public int from(int offset, boolean forward) {
            if (starts.length == 0) {
                return -1;
            }
            int i = Arrays.binarySearch(starts, offset);
            int at = i >= 0 ? i : -i - 1;
            return Math.floorMod(forward ? at : at - 1, starts.length);
        }
    }

    /** A text that ends a search from another thread: a bad regular expression can take for ever. */
    private record Stoppable(String text, int from, int to, BooleanSupplier stop) implements CharSequence {
        @Override
        public int length() {
            return to - from;
        }

        @Override
        public char charAt(int index) {
            if (stop.getAsBoolean()) {
                throw new java.util.concurrent.CancellationException();
            }
            return text.charAt(from + index);
        }

        @Override
        public CharSequence subSequence(int start, int end) {
            return new Stoppable(text, from + start, from + end, stop);
        }

        @Override
        public String toString() {
            return text.substring(from, to);
        }
    }

    private Matches matches = NONE;
    private int current = -1;
    private int origin;

    /** All matches; null when it was stopped. May be used from any thread. */
    public static Matches find(String text, Query q, BooleanSupplier stop) {
        return q.text().isEmpty() ? NONE : find(text, q.pattern(), q.regex(), stop);
    }

    /** @param slow the pattern is the user's own and could take for ever, so it has to be stoppable */
    public static Matches find(String text, Pattern p, boolean slow, BooleanSupplier stop) {
        int[] starts = new int[64];
        int[] ends = new int[64];
        int n = 0;
        try {
            Matcher m = p.matcher(slow ? new Stoppable(text, 0, text.length(), stop) : text);
            while (m.find()) {
                if (m.end() == m.start()) {
                    continue; // "x*" also matches nothing, everywhere
                }
                if (n == LIMIT) {
                    return new Matches(Arrays.copyOf(starts, n), Arrays.copyOf(ends, n), true);
                }
                if (n == starts.length) {
                    starts = Arrays.copyOf(starts, n * 2);
                    ends = Arrays.copyOf(ends, n * 2);
                }
                starts[n] = m.start();
                ends[n++] = m.end();
            }
        } catch (java.util.concurrent.CancellationException e) {
            return null;
        }
        return new Matches(Arrays.copyOf(starts, n), Arrays.copyOf(ends, n), false);
    }

    /** The search begins, or the user clicked elsewhere: matches are counted from here. */
    public void startAt(int offset) {
        origin = offset;
        current = -1;
    }

    /** Takes the result of a search. {@code jump} makes the first match from the start point the current one. */
    public void show(Matches m, boolean jump) {
        matches = m;
        current = jump ? m.from(origin, true) : -1;
    }

    public void clear() {
        matches = NONE;
        current = -1;
    }

    /** Goes to the next or previous match and round at the ends; false without matches. */
    public boolean step(boolean forward) {
        if (matches.size() == 0) {
            return false;
        }
        current = current < 0 ? matches.from(origin, forward) : Math.floorMod(current + (forward ? 1 : -1), matches.size());
        origin = matches.starts()[current];
        return true;
    }

    public Matches matches() {
        return matches;
    }

    /** Index of the current match, or -1. */
    public int current() {
        return current;
    }

    public int start() {
        return matches.starts()[current];
    }

    public int end() {
        return matches.ends()[current];
    }

    /** "3 of 17", "No matches", "More than 5,000 matches". */
    public String summary() {
        int n = matches.size();
        if (n == 0) {
            return "No matches";
        }
        String total = String.format(java.util.Locale.US, "%,d", n) + (matches.cut() ? "+" : "");
        return current >= 0 ? String.format(java.util.Locale.US, "%,d", current + 1) + " of " + total : total + (n == 1 ? " match" : " matches");
    }
}
