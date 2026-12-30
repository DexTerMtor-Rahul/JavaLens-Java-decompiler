package com.javalens.ui.common.search;

import com.javalens.core.TextSearch;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** How searches talk about themselves. Numbers and times read the same everywhere. */
public final class SearchTexts {
    private SearchTexts() {
    }

    /** 12,345. */
    public static String count(long n) {
        return String.format(Locale.ENGLISH, "%,d", n);
    }

    /** "1 match", "62 matches". */
    public static String count(long n, String one, String many) {
        return count(n) + " " + (n == 1 ? one : many);
    }

    /** "12 ms", "1.2 s", "3 min 5 s". */
    public static String time(long millis) {
        return millis < 1000 ? millis + " ms" : millis < 60_000 ? String.format(Locale.ENGLISH, "%.1f s", millis / 1000.0)
                : millis / 60_000 + " min " + millis / 1000 % 60 + " s";
    }

    /** Joins what there is to say with " · ". */
    static String line(String... parts) {
        List<String> said = new ArrayList<>();
        for (String p : parts) {
            if (p != null && !p.isEmpty()) {
                said.add(p);
            }
        }
        return String.join(" · ", said);
    }

    /** "about 3 min left", or empty when it is too early to say or nearly done. */
    static String left(int done, int total, long millis) {
        if (done <= 20 || total <= done || millis <= 3000) {
            return "";
        }
        long seconds = Math.round((total - done) * (millis / 1000.0) / done);
        return seconds >= 90 ? "about " + Math.round(seconds / 60.0) + " min left" : seconds >= 10 ? "about " + seconds + " s left" : "";
    }

    /** What a search in code had to do, and what went wrong. */
    public static String effort(TextSearch.Summary s) {
        String decompiled = s.everyClass() ? "every class decompiled (" + count(s.candidates()) + ")"
                : count(s.candidates(), "class", "classes") + " decompiled";
        return line(decompiled,
                s.undecompiled() > 0 ? count(s.undecompiled(), "class", "classes") + " could not be decompiled" : "",
                s.unreadable() > 0 ? count(s.unreadable(), "unreadable file", "unreadable files") + " skipped" : "");
    }

    /** The numbers behind a search in code, one a line. */
    public static List<String> statistics(TextSearch.Summary s) {
        return List.of("Words looked for in class files: " + (s.words().isEmpty() ? "none" : s.words()),
                "Classes found by the word index: " + count(s.fromIndex()),
                "Class files read (names and texts only): " + count(s.poolScanned()) + ", " + String.format(Locale.ENGLISH, "%.1f MB", s.bytesRead() / 1e6),
                "Files checked: " + count(s.classesScanned()) + " in " + time(s.scanMillis()),
                "Classes decompiled: " + count(s.candidates()) + " (" + count(s.cacheHits()) + " from the cache)",
                "Total: " + time(s.millis()));
    }
}
