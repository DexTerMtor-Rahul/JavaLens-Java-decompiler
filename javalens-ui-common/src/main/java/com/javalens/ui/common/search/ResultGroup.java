package com.javalens.ui.common.search;

import com.javalens.index.IndexedArchive;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Results that belong together: those of a rule, of an archive, or of a file. Only for the UI thread. */
public final class ResultGroup implements ResultRow {
    public enum Kind { ALL, RULE, ARCHIVE, FILE }

    private final Kind kind;
    private final ResultGroup parent;
    private final String label;
    private final String detail;
    /** The first result, which tells what the archive or file is. */
    private final Found first;
    final List<ResultRow> children = new ArrayList<>();
    int hits;

    ResultGroup(Kind kind, ResultGroup parent, String label, String detail, Found first) {
        this.kind = kind;
        this.parent = parent;
        this.label = label;
        this.detail = detail;
        this.first = first;
    }

    public Kind kind() {
        return kind;
    }

    /** The group it is in; null for the one that holds all. */
    public ResultGroup parent() {
        return parent;
    }

    /** Name of the archive or rule, or the simple name of the class or file. */
    public String label() {
        return label;
    }

    /** The package or folder, or what the archive is in; may be null. */
    public String detail() {
        return detail;
    }

    public List<ResultRow> children() {
        return Collections.unmodifiableList(children);
    }

    /** Results in here, at any depth. */
    public int hits() {
        return hits;
    }

    /** One result of the archive or file. */
    public Found example() {
        return first;
    }

    public IndexedArchive archive() {
        return first == null ? null : first.archive();
    }

    /** Everything found in here, in the order it is shown. */
    public List<Found> found() {
        List<Found> out = new ArrayList<>();
        for (ResultRow r : children) {
            if (r instanceof ResultGroup g) {
                out.addAll(g.found());
            } else if (r instanceof Found f) {
                out.add(f);
            }
        }
        return out;
    }

    @Override
    public String toString() {
        return label + " (" + hits + ")";
    }
}
