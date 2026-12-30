package com.javalens.search;

/** One search result. Immutable. */
public final class SearchHit {

    public enum Kind {
        /** Found in decompiled Java source. */
        SOURCE,
        /** Found in a text resource (.java, .js, .xml, .properties, .jsp, ...). */
        TEXT,
        /**
         * Found only in the constant pool (e.g. inside a method descriptor), not in
         * the decompiled text. Line is -1 and lineText is the constant pool entry.
         */
        BYTECODE
    }

    private final String entryPath;
    private final int line;
    private final int column;
    private final String lineText;
    private final String term;
    private final Kind kind;

    public SearchHit(String entryPath, int line, int column, String lineText, String term, Kind kind) {
        this.entryPath = entryPath;
        this.line = line;
        this.column = column;
        this.lineText = lineText;
        this.term = term;
        this.kind = kind;
    }

    public String entryPath() { return entryPath; }
    /** 1-based line number, or -1 for {@link Kind#BYTECODE} hits. */
    public int line() { return line; }
    /** 1-based column of the match start. */
    public int column() { return column; }
    public String lineText() { return lineText; }
    /** The search term (or regex) that matched. */
    public String term() { return term; }
    public Kind kind() { return kind; }

    @Override
    public String toString() {
        return entryPath + ":" + line + ":" + column + " [" + kind + "] " + lineText;
    }
}
