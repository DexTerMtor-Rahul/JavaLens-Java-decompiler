package com.javalens.ui.common.search;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * One text box and its results, for the search station and for quick search. Names are searched
 * while the user types; code, references and bytecode wait for {@link #enter}. Results of another
 * kind for the same question stay, so changing the chip costs nothing. Only for the UI thread.
 */
public final class SearchSession {
    private final Searches searches;
    private final int pauseMillis;
    private final int typedLimit;
    private final List<Runnable> listeners = new ArrayList<>();
    /** What is shown for each kind; it can still be the answer to the question before. */
    private final Map<SearchKind, Results> shown = new EnumMap<>(SearchKind.class);
    /** Searches in the index that have found nothing to show yet. */
    private final Map<SearchKind, Results> coming = new EnumMap<>(SearchKind.class);
    private SearchRequest request = SearchRequest.EMPTY;
    private int asked;
    private boolean pausing;

    /** @param pauseMillis how long the user has to stop typing before the search starts */
    public SearchSession(Searches searches, int pauseMillis) {
        this(searches, pauseMillis, 0);
    }

    /** @param typedLimit most names of one kind, for a box that shows only the best ones; 0 for as many as fit a list */
    public SearchSession(Searches searches, int pauseMillis, int typedLimit) {
        this.searches = searches;
        this.pauseMillis = pauseMillis;
        this.typedLimit = typedLimit;
    }

    public SearchRequest request() {
        return request;
    }

    /** Called after results, counts or the request changed. */
    public void onChange(Runnable r) {
        listeners.add(r);
    }

    private void changed() {
        List.copyOf(listeners).forEach(Runnable::run);
    }

    // ------------------------------------------------------------------ asking

    /** The search bar says something else now. Names are searched after a short pause. */
    public void ask(SearchRequest r) {
        if (r.equals(request)) {
            return;
        }
        request = r;
        for (SearchKind k : SearchKind.single()) {
            Results old = coming.get(k);
            if (old != null && !isCurrent(old)) {
                old.stop();
                coming.remove(k);
            }
            old = shown.get(k);
            if (old != null && !isCurrent(old)) {
                old.stop();
                if (k != r.kind() && !(r.kind() == SearchKind.ALL && k.isTyped())) {
                    shown.remove(k); // nobody looks at them
                }
            }
        }
        int me = ++asked;
        pausing = true;
        if (pauseMillis == 0) {
            typed(me);
        } else {
            CompletableFuture.delayedExecutor(pauseMillis, TimeUnit.MILLISECONDS, searches.ui()).execute(() -> typed(me));
        }
        changed();
    }

    /** The archives or their index changed, so everything has to be looked up again. */
    public void askAgain() {
        for (SearchKind k : SearchKind.single()) {
            stop(shown.get(k));
            stop(coming.remove(k));
            if (!k.isTyped()) {
                shown.remove(k);
            }
        }
        typedKinds().forEach(k -> start(k, limit(k)));
        changed();
    }

    /** The index knows more now. Only names are looked up again: the other searches read the files themselves. */
    public void indexGrew() {
        typedKinds().forEach(k -> start(k, limit(k)));
    }

    /** Starts the searches in the index that have no answer yet. */
    private void typed(int me) {
        if (me != asked) {
            return;
        }
        pausing = false;
        for (SearchKind k : SearchKind.single()) {
            if (k.isTyped() && !typedKinds().contains(k) && shown.containsKey(k) && !isCurrent(shown.get(k))) {
                shown.remove(k);
            }
        }
        for (SearchKind k : typedKinds()) {
            if (!isCurrent(shown.get(k)) && !coming.containsKey(k)) {
                start(k, limit(k));
            }
        }
        changed();
    }

    private int limit(SearchKind k) {
        return typedLimit > 0 && k.isTyped() ? typedLimit : Searches.firstLimit(request, k);
    }

    /** The kinds to search for on every key. A prefix such as {@code m:} says it better than the chip. */
    private List<SearchKind> typedKinds() {
        Prefixes p = Prefixes.of(request.text());
        SearchKind k = p.kind() != null ? p.kind() : request.kind();
        if (request.fault() != null || p.text().isBlank() && k != SearchKind.STRINGS) {
            return List.of();
        }
        if (k != SearchKind.ALL) {
            return k.isTyped() ? List.of(k) : List.of();
        }
        return p.annotated() ? List.of(SearchKind.TYPES, SearchKind.MEMBERS) : SearchKind.single().stream().filter(SearchKind::isTyped).toList();
    }

    /** The kinds that wait for Enter. */
    private List<SearchKind> enteredKinds() {
        Prefixes p = Prefixes.of(request.text());
        SearchKind k = p.kind() != null ? p.kind() : request.kind();
        if (request.fault() != null || p.text().isBlank() || p.annotated()) {
            return List.of();
        }
        if (k != SearchKind.ALL) {
            return k.isTyped() ? List.of() : List.of(k);
        }
        // A text that rules no class out would take minutes: All offers that search but doesn't start it.
        return Searches.everyClass(request) ? List.of(SearchKind.REFERENCES) : List.of(SearchKind.CODE, SearchKind.REFERENCES);
    }

    /** Runs what waits for Enter. False when that is done already, so Enter can open a result. */
    public boolean enter() {
        if (pausing) {
            typed(asked);
        }
        List<SearchKind> open = enteredKinds().stream().filter(k -> !isCurrent(shown.get(k))).toList();
        open.forEach(k -> start(k, limit(k)));
        if (!open.isEmpty()) {
            changed();
        }
        return !open.isEmpty();
    }

    /** True when {@link #enter} would search for something. */
    public boolean waitsForEnter() {
        return enteredKinds().stream().anyMatch(k -> !isCurrent(shown.get(k)));
    }

    /** Searching the code for this text means decompiling every class, which takes minutes on a large archive. */
    public boolean isSlow() {
        Prefixes p = Prefixes.of(request.text());
        return request.fault() == null && !p.text().isBlank() && !p.annotated() && Searches.everyClass(request);
    }

    /** Runs one search now, whatever the chip says; also again. */
    public void run(SearchKind kind) {
        start(kind, limit(kind));
        changed();
    }

    /** Lists ten times as many. */
    public void more(SearchKind kind) {
        Results r = shown.get(kind);
        if (r != null && r.isCut()) {
            start(kind, r.limit() * 10);
            changed();
        }
    }

    /** True when {@link #more} finds more. */
    public boolean canHaveMore(Results r) {
        return r != null && r.isCut() && !r.isRunning() && (r.kind() != SearchKind.REFERENCES);
    }

    private void start(SearchKind kind, int limit) {
        stop(coming.remove(kind));
        stop(shown.get(kind));
        Results r = searches.start(request, kind, limit);
        if (kind.isTyped()) {
            // The old names stay until there are new ones, so the list doesn't flicker.
            coming.put(kind, r);
        } else {
            shown.put(kind, r);
        }
        r.onChange(() -> {
            if (coming.get(kind) == r && (!r.isRunning() || r.tree().size() > 0)) {
                coming.remove(kind);
                shown.put(kind, r);
            }
            if (shown.get(kind) == r) {
                changed();
            }
        });
    }

    private static void stop(Results r) {
        if (r != null) {
            r.stop();
        }
    }

    /** Stops what runs; what was found so far stays. */
    public void stop() {
        shown.values().forEach(SearchSession::stop);
    }

    // ------------------------------------------------------------------ what there is

    private boolean isCurrent(Results r) {
        return r != null && r.request().asksTheSame(request, r.kind());
    }

    /** The results of one kind, or null. They can be older than the request; see {@link #isOld}. */
    public Results results(SearchKind kind) {
        return shown.get(kind);
    }

    /** True for results of a question that was changed since. */
    public boolean isOld(Results r) {
        return r != null && !isCurrent(r);
    }

    /** How many results a kind has for this request, or -1 when that isn't known. */
    public int count(SearchKind kind) {
        if (kind == SearchKind.ALL) {
            if (request.kind() != SearchKind.ALL && SearchKind.single().stream().anyMatch(k -> k.isTyped() && count(k) < 0)) {
                return -1; // nobody has looked for all of it yet
            }
            int all = -1;
            for (SearchKind k : SearchKind.single()) {
                int n = count(k);
                all = n < 0 ? all : Math.max(all, 0) + n;
            }
            return all;
        }
        Results r = shown.get(kind);
        return !isCurrent(r) || r.error() != null || r.isRunning() && r.tree().size() == 0 ? -1 : r.total();
    }

    /** One of the longer searches runs. */
    public boolean isRunning() {
        return shown.values().stream().anyMatch(r -> r.isRunning() && !r.kind().isTyped());
    }

    /** Names are still being looked up. */
    public boolean isLooking() {
        return pausing || !coming.isEmpty();
    }
}
