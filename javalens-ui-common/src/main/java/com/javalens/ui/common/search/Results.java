package com.javalens.ui.common.search;

import com.javalens.index.query.ConstantPoolSearch;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * What one search has found so far, and how it is getting on. It fills up while the search runs.
 * Only for the UI thread.
 */
public final class Results {
    public enum State { RUNNING, DONE, STOPPED, FAILED }

    private final SearchRequest request;
    private final SearchKind kind;
    private final ResultTree tree;
    private final int limit;
    private final List<Runnable> listeners = new ArrayList<>();
    private Runnable stop = () -> { };

    State state = State.RUNNING;
    double fraction = -1;
    String progress = "";
    /** What was found outside the limit is counted here too. */
    int total;
    boolean cut;
    private boolean emptied;
    boolean atLeast;
    long millis;
    String note;
    String extra;
    String error;
    List<String> statistics = List.of();
    Map<ConstantPoolSearch.Kind, Integer> others = Map.of();
    Pattern marks;

    /**
     * @param request what was asked, or null when no text was: Find Usages and Security Scan
     * @param kind    the chip it belongs to, or null
     */
    Results(SearchRequest request, SearchKind kind, ResultTree.Shape shape, int limit) {
        this.request = request;
        this.kind = kind;
        this.limit = limit;
        tree = new ResultTree(shape);
    }

    public SearchRequest request() {
        return request;
    }

    public SearchKind kind() {
        return kind;
    }

    public ResultTree tree() {
        return tree;
    }

    public State state() {
        return state;
    }

    public boolean isRunning() {
        return state == State.RUNNING;
    }

    /** How far it is, for example "checked 1,204 / 3,010 files · about 2 min left". */
    public String progress() {
        return progress;
    }

    /** 0 to 1, or -1 when it isn't known. */
    public double fraction() {
        return fraction;
    }

    /** How many there are, also those that are not listed. */
    public int total() {
        return Math.max(total, tree.all().size());
    }

    /** {@link #total} may be too low: the search ended when it had enough. */
    public boolean isAtLeast() {
        return atLeast;
    }

    /** Only the first ones are listed. */
    public boolean isCut() {
        return cut;
    }

    int limit() {
        return limit;
    }

    /** Something the user should know about these results, or null. */
    public String note() {
        return note;
    }

    /** What went wrong, or null. */
    public String error() {
        return error;
    }

    /** The numbers behind it, one a line; empty when there is nothing more to say. */
    public List<String> statistics() {
        return statistics;
    }

    /** Nothing was found, but these other kinds of names exist: kind → how many. */
    public Map<ConstantPoolSearch.Kind, Integer> others() {
        return others;
    }

    /** What to mark in the text of a result, or null. */
    public Pattern marks() {
        return marks;
    }

    /** "62 matches in 46 files · 1.2 s", and how far it is while it runs. */
    public String summary() {
        if (state == State.FAILED) {
            return "Failed";
        }
        int n = tree.size();
        String found = kind == null ? SearchTexts.count(n, "result", "results") : kind.counted(n);
        if (cut && n == tree.all().size()) {
            found = "First " + SearchTexts.count(n) + " of " + (atLeast ? "more than " : "") + (kind == null ? SearchTexts.count(total()) : kind.counted(total()));
        }
        String in = tree.files() > 0 ? " in " + SearchTexts.count(tree.files(), "file", "files") : "";
        return SearchTexts.line(found + in, extra, state == State.RUNNING ? progress.isEmpty() ? "searching…" : progress
                : (state == State.STOPPED ? "stopped after " : "") + SearchTexts.time(millis));
    }

    // ------------------------------------------------------------------ while it runs

    /** Ends the search; what was found stays. */
    public void stop() {
        if (isRunning()) {
            stop.run();
        }
    }

    void onStop(Runnable r) {
        stop = r;
    }

    /** Called after something changed. */
    public void onChange(Runnable r) {
        listeners.add(r);
    }

    void changed() {
        List.copyOf(listeners).forEach(Runnable::run);
    }

    public void remove(List<? extends ResultRow> rows) {
        int before = tree.all().size();
        tree.remove(rows);
        total = Math.max(0, total - (before - tree.all().size()));
        emptied = tree.all().isEmpty();
        changed();
    }

    /** Everything that was found has been taken out of the list again. */
    public boolean isEmptied() {
        return emptied;
    }

    public void setFilter(java.util.function.Predicate<Found> f) {
        tree.setFilter(f);
        changed();
    }
}
