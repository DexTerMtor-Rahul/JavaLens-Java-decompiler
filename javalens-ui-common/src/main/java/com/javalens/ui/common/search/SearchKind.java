package com.javalens.ui.common.search;

import com.javalens.index.SymbolKind;
import com.javalens.index.query.Query;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/** What a search looks for; one chip each. */
public enum SearchKind {
    ALL("All", "result", "results", true, Set.of()),
    TYPES("Types", "type", "types", true, Query.TYPES),
    MEMBERS("Members", "member", "members", true, EnumSet.of(SymbolKind.METHOD, SymbolKind.FIELD)),
    STRINGS("Strings", "string", "strings", true, EnumSet.of(SymbolKind.STRING, SymbolKind.NUMBER)),
    CODE("Code", "match", "matches", false, Set.of()),
    REFERENCES("References", "match", "matches", false, Set.of()),
    FILES("Files", "file or line", "files and lines", true, Query.RESOURCES),
    BYTECODE("Bytecode", "instruction", "instructions", false, Set.of());

    private final String label;
    private final String one;
    private final String many;
    private final boolean typed;
    private final Set<SymbolKind> symbols;

    SearchKind(String label, String one, String many, boolean typed, Set<SymbolKind> symbols) {
        this.label = label;
        this.one = one;
        this.many = many;
        this.typed = typed;
        this.symbols = symbols;
    }

    public String label() {
        return label;
    }

    /** "1 match", "62 matches". */
    public String counted(long n) {
        return SearchTexts.count(n, one, many);
    }

    /** It is quick enough to run on every key; the others wait for Enter. */
    public boolean isTyped() {
        return typed;
    }

    /** The kinds of symbols it finds in the index; empty for those that read class files. */
    public Set<SymbolKind> symbols() {
        return symbols;
    }

    /** All but {@link #ALL}, in the order of the chips. */
    public static List<SearchKind> single() {
        return Arrays.stream(values()).filter(k -> k != ALL).toList();
    }

    /** The kind of this name, or {@link #ALL}: settings can hold anything. */
    public static SearchKind of(String name) {
        return Arrays.stream(values()).filter(k -> k.name().equals(name)).findFirst().orElse(ALL);
    }
}
