package com.javalens.ui.common.compare;

import com.javalens.core.SourceDocument;
import com.javalens.ui.common.text.LineIndex;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * What one engine made of a class. Lines of two outputs belong together when they come from the
 * same line of the original source. All lines are counted from 1; 0 stands for none.
 */
public final class Output {
    private static final Pattern LABEL = Pattern.compile("L\\d+");

    private final SourceDocument source;
    private final LineIndex text;
    private final int[] originals;
    /** Original line to the first line that comes from it. */
    private final TreeMap<Integer, Integer> first = new TreeMap<>();

    public Output(SourceDocument source) {
        this.source = source;
        text = new LineIndex(source.text());
        originals = source.lineMap().toArray();
        for (int i = 0; i < originals.length; i++) {
            if (originals[i] > 0) {
                first.putIfAbsent(originals[i], i + 1);
            }
        }
    }

    public SourceDocument source() {
        return source;
    }

    /** False when the class was compiled without line numbers: then nothing can be put beside each other. */
    public boolean hasLines() {
        return !first.isEmpty();
    }

    public int originalOf(int line) {
        return line >= 1 && line <= originals.length ? originals[line - 1] : 0;
    }

    /** The first line from {@code line} on that comes from a line of the original. Declarations and braces often don't. */
    public int mappedFrom(int line) {
        for (int l = Math.max(1, line); l <= originals.length; l++) {
            if (originals[l - 1] > 0) {
                return l;
            }
        }
        return 0;
    }

    /** The first line that comes from an original line, or from the closest one before it. */
    public int lineOf(int original) {
        Map.Entry<Integer, Integer> e = first.floorEntry(original);
        return e == null ? 0 : e.getValue();
    }

    /**
     * The line that belongs beside a line of another output. Between lines that both know, the
     * distance stays the same.
     */
    public int beside(Output other, int line) {
        int known = other.mappedFrom(line);
        int here = known == 0 ? 0 : lineOf(other.originalOf(known));
        return here == 0 ? 0 : Math.max(1, here - (known - line));
    }

    /** Every line that comes from one of these, counted from 0. */
    public BitSet linesOf(Collection<Integer> of) {
        Set<Integer> wanted = new HashSet<>(of);
        BitSet lines = new BitSet();
        for (int i = 0; i < originals.length; i++) {
            if (wanted.contains(originals[i])) {
                lines.set(i);
            }
        }
        return lines;
    }

    /**
     * Original lines of which two outputs say different things. Only white space doesn't count,
     * so {@code this.} and casts do. A line that only one of them has is no difference: engines
     * leave different ones out.
     */
    public static List<Integer> differences(Output a, Output b) {
        Map<Integer, StringBuilder> x = a.statements();
        Map<Integer, StringBuilder> y = b.statements();
        List<Integer> differ = new ArrayList<>();
        x.forEach((line, s) -> {
            StringBuilder t = y.get(line);
            if (t != null && s.compareTo(t) != 0) {
                differ.add(line);
            }
        });
        return differ;
    }

    private Map<Integer, StringBuilder> statements() {
        Map<Integer, StringBuilder> all = new TreeMap<>();
        for (int i = 0; i < Math.min(originals.length, text.lines()); i++) {
            if (originals[i] > 0) {
                StringBuilder s = all.computeIfAbsent(originals[i], k -> new StringBuilder());
                text.line(i).chars().filter(c -> !Character.isWhitespace(c)).forEach(c -> s.append((char) c));
            }
        }
        return all;
    }

    /** The label of the bytecode that a line belongs to, such as {@code L3}, or an empty text. */
    public String labelAt(int line) {
        for (int i = Math.min(line, text.lines()) - 1; i >= 0; i--) {
            String l = text.line(i).strip();
            if (LABEL.matcher(l).matches()) {
                return l;
            }
            String[] parts = l.startsWith("LINENUMBER") ? l.split(" ") : new String[0];
            if (parts.length >= 3) {
                return parts[2];
            }
        }
        return "";
    }
}
