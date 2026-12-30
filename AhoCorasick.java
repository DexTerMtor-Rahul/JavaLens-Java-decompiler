package com.javalens.search;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Regex search using java.util.regex.
 *
 * <p>Note: java.util.regex is a backtracking engine, so a badly written user
 * regex such as {@code (a+)+b} can take exponential time. If users type
 * arbitrary regexes, consider swapping in Google's RE2J
 * ({@code com.google.re2j.Pattern}, same API shape), which guarantees linear time.
 */
public final class RegexMatcher implements TextMatcher {

    private final Pattern[] compiled;
    private final String[] sources;

    public RegexMatcher(List<String> regexes, boolean ignoreCase) {
        if (regexes == null || regexes.isEmpty()) {
            throw new IllegalArgumentException("At least one regex is required");
        }
        int flags = ignoreCase ? (Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE) : 0;
        this.sources = regexes.toArray(new String[0]);
        this.compiled = new Pattern[sources.length];
        for (int i = 0; i < sources.length; i++) {
            compiled[i] = Pattern.compile(sources[i], flags | Pattern.MULTILINE);
        }
    }

    @Override
    public void search(CharSequence text, MatchSink sink) {
        for (int p = 0; p < compiled.length; p++) {
            Matcher m = compiled[p].matcher(text);
            while (m.find()) {
                if (m.end() == m.start()) {
                    continue; // ignore empty matches
                }
                if (!sink.onMatch(p, m.start(), m.end())) {
                    return;
                }
            }
        }
    }

    @Override
    public String pattern(int patternIndex) {
        return sources[patternIndex];
    }
}
