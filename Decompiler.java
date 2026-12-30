package com.javalens.search;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Immutable description of what to search for. Build with {@link #of(String...)}. */
public final class SearchQuery {

    public enum Scope {
        /**
         * Fast mode. Finds class/method/field names, string literals, annotations,
         * imports and anything else stored in the class file's constant pool.
         * Classes whose constant pool cannot match are skipped WITHOUT decompiling.
         */
        SYMBOLS_AND_STRINGS,
        /**
         * Exhaustive mode. Decompiles every class and searches the full source text,
         * so it also finds keywords, operators and decompiler-generated names
         * (e.g. "if (x > 5)", "var3"). Slower; use the decompile cache or
         * {@link TrigramIndex} for repeated searches.
         */
        FULL_SOURCE
    }

    private final List<String> terms;
    private final boolean ignoreCase;
    private final boolean regex;
    private final boolean wholeWord;
    private final Scope scope;
    private final int maxHitsPerFile;

    private SearchQuery(Builder b) {
        this.terms = Collections.unmodifiableList(new ArrayList<>(b.terms));
        this.ignoreCase = b.ignoreCase;
        this.regex = b.regex;
        this.wholeWord = b.wholeWord;
        this.scope = b.scope;
        this.maxHitsPerFile = b.maxHitsPerFile;
    }

    public static Builder of(String... terms) {
        return new Builder(Arrays.asList(terms));
    }

    public static Builder of(List<String> terms) {
        return new Builder(terms);
    }

    public List<String> terms() { return terms; }
    public boolean isIgnoreCase() { return ignoreCase; }
    public boolean isRegex() { return regex; }
    public boolean isWholeWord() { return wholeWord; }
    public Scope scope() { return scope; }
    public int maxHitsPerFile() { return maxHitsPerFile; }

    public static final class Builder {
        private final List<String> terms;
        private boolean ignoreCase;
        private boolean regex;
        private boolean wholeWord;
        private Scope scope = Scope.SYMBOLS_AND_STRINGS;
        private int maxHitsPerFile = 1000;

        private Builder(List<String> terms) {
            if (terms == null || terms.isEmpty()) {
                throw new IllegalArgumentException("At least one search term is required");
            }
            for (String t : terms) {
                if (t == null || t.isEmpty()) {
                    throw new IllegalArgumentException("Search terms must not be empty");
                }
            }
            this.terms = terms;
        }

        public Builder ignoreCase(boolean v) { this.ignoreCase = v; return this; }
        public Builder regex(boolean v) { this.regex = v; return this; }
        /** Match only whole Java identifiers ("Claim" will not match "ClaimService"). */
        public Builder wholeWord(boolean v) { this.wholeWord = v; return this; }
        public Builder scope(Scope v) { this.scope = v; return this; }
        public Builder maxHitsPerFile(int v) { this.maxHitsPerFile = Math.max(1, v); return this; }
        public SearchQuery build() { return new SearchQuery(this); }
    }
}
