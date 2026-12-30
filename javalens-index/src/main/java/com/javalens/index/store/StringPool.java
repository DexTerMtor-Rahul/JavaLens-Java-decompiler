package com.javalens.index.store;

import java.util.Arrays;

/**
 * The sorted string pool of a segment: ids are positions in case-insensitive order (ties by exact
 * order), so sorting by id is sorting by name and lookups are binary searches.
 */
public interface StringPool {

    int size();

    /** The string with id {@code id}, or null for a negative id. */
    String get(int id);

    /** Id of {@code s}, or -1. */
    int find(String s);

    /** A cursor for scanning strings, cheapest when ids are visited in increasing order. Not thread-safe. */
    Cursor cursor();

    /** Bytes this pool holds on the Java heap. */
    long heapBytes();

    /** Calls {@code sink} with the id of every string that contains {@code s}, in ascending order. */
    default void forEachContaining(String s, java.util.function.IntConsumer sink) {
        for (int id = 0, n = size(); id < n; id++) {
            if (get(id).contains(s)) {
                sink.accept(id);
            }
        }
    }

    /** Pool order: case-insensitive, then exact. */
    static int compare(String a, String b) {
        int c = String.CASE_INSENSITIVE_ORDER.compare(a, b);
        return c != 0 ? c : a.compareTo(b);
    }

    /**
     * The current string of a scan, readable as chars without creating a {@link String}, so search
     * loops can test and reject most names on their bytes alone. Valid until the next
     * {@link #seek}.
     */
    interface Cursor extends CharSequence {
        /** Positions on string {@code id}. */
        void seek(int id);

        /** True when every char of {@code pattern} occurs in order in the current string, ignoring case. */
        boolean subsequenceIgnoreCase(String pattern);

        /** First index of {@code pattern} in the current string ignoring case, or -1. */
        int indexOfIgnoreCase(String pattern);

        /** The current string. */
        String string();

        @Override
        default CharSequence subSequence(int start, int end) {
            return string().subSequence(start, end);
        }
    }

    static StringPool of(String[] sorted) {
        return new ArrayStringPool(sorted);
    }

    /** Heap pool over a sorted array (used while building). */
    final class ArrayStringPool implements StringPool {
        private final String[] strings;

        ArrayStringPool(String[] strings) {
            this.strings = strings;
        }

        @Override
        public int size() {
            return strings.length;
        }

        @Override
        public String get(int id) {
            return id < 0 ? null : strings[id];
        }

        @Override
        public int find(String s) {
            int i = Arrays.binarySearch(strings, s, StringPool::compare);
            return i >= 0 ? i : -1;
        }

        @Override
        public long heapBytes() {
            long b = 16L + 4L * strings.length;
            for (String s : strings) {
                b += 40 + s.length();
            }
            return b;
        }

        @Override
        public Cursor cursor() {
            return new Cursor() {
                private String cur = "";

                @Override
                public void seek(int id) {
                    cur = strings[id];
                }

                @Override
                public int length() {
                    return cur.length();
                }

                @Override
                public char charAt(int index) {
                    return cur.charAt(index);
                }

                @Override
                public boolean subsequenceIgnoreCase(String pattern) {
                    return StringPool.subsequence(pattern, cur);
                }

                @Override
                public int indexOfIgnoreCase(String pattern) {
                    return StringPool.indexOfIgnoreCase(cur, pattern);
                }

                @Override
                public String string() {
                    return cur;
                }

                @Override
                public String toString() {
                    return cur;
                }
            };
        }
    }

    static boolean subsequence(String pattern, CharSequence name) {
        int j = 0;
        int n = name.length();
        for (int i = 0; i < pattern.length(); i++) {
            char c = Character.toLowerCase(pattern.charAt(i));
            while (j < n && Character.toLowerCase(name.charAt(j)) != c) {
                j++;
            }
            if (j++ >= n) {
                return false;
            }
        }
        return true;
    }

    static int indexOfIgnoreCase(String hay, String needle) {
        int n = needle.length();
        for (int i = 0; i + n <= hay.length(); i++) {
            if (hay.regionMatches(true, i, needle, 0, n)) {
                return i;
            }
        }
        return -1;
    }
}
