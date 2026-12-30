package com.javalens.fx.features.search;

import com.javalens.api.vfs.Archive;
import com.javalens.api.vfs.Entry;
import com.javalens.core.JavaLens;
import com.javalens.core.Settings;
import com.javalens.core.TaskScheduler.Priority;
import com.javalens.core.WorkspaceListener;
import com.javalens.fx.components.Rows;
import com.javalens.fx.workbench.EditorArea.How;
import com.javalens.fx.workbench.Subject;
import com.javalens.fx.workbench.Workbench;
import com.javalens.index.Sym;
import com.javalens.ui.common.editor.Symbols;
import com.javalens.ui.common.platform.Messages;
import com.javalens.ui.common.platform.Services;
import com.javalens.ui.common.search.Found;
import com.javalens.ui.common.search.ResultPlaces;
import com.javalens.ui.common.search.SearchEngines;
import com.javalens.ui.common.search.SearchHistory;
import com.javalens.ui.common.search.SearchKind;
import com.javalens.ui.common.search.SearchRequest;
import com.javalens.ui.common.search.SearchScope;
import com.javalens.ui.common.search.Searches;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/** What all search windows share: the searches, where they look, what was asked before, and how a result opens. */
final class Desk {
    final Workbench workbench;
    final Services services;
    final JavaLens lens;
    final Settings settings;
    final Searches searches;
    final SearchHistory history;
    private final List<Runnable> onFilters = new ArrayList<>();
    private SearchScope scope = SearchScope.EVERYWHERE;
    /** The user didn't choose this scope in a search window: it is the folder they were on. */
    private boolean borrowed;
    /** What quick search was asked last; it starts with it. */
    String lastQuick = "";

    Desk(Workbench w) {
        workbench = w;
        services = w.services();
        lens = services.lens();
        settings = lens.settings();
        searches = new Searches(SearchEngines.of(lens), services.ui(), work -> {
            try {
                lens.scheduler().run(Priority.SEARCH, work);
            } catch (RejectedExecutionException e) {
                // JavaLens is closing: nobody waits for it any more.
            }
        }, services.tasks());
        history = new SearchHistory(settings);
        services.preferences().follow(s -> s.includeLibrariesInSearch, on -> tell());
        lens.workspace().addListener(new WorkspaceListener() {
            @Override
            public void archivesChanged() {
                services.ui().execute(() -> {
                    if (!scope.isEverywhere() && !isOpen(scope.archive())) {
                        setScope(SearchScope.EVERYWHERE);
                    }
                });
            }
        });
    }

    private boolean isOpen(Archive a) {
        return lens.workspace().roots().contains(a.outermost());
    }

    // ------------------------------------------------------------------ one scope and one libraries setting for all

    SearchScope scope() {
        return scope;
    }

    void setScope(SearchScope s) {
        borrowed = false;
        if (!scope.equals(s)) {
            scope = s;
            tell();
        }
    }

    /** Looks in the place a command is about, as long as the next one isn't about another. */
    void borrowScope(SearchScope s) {
        boolean all = s != null && s.folders().isEmpty() && lens.workspace().roots().equals(List.of(s.archive()));
        if (s != null) {
            setScope(all ? SearchScope.EVERYWHERE : s);
            borrowed = !all;
        } else if (borrowed) {
            setScope(SearchScope.EVERYWHERE);
        }
    }

    void setLibraries(boolean on) {
        if (settings.includeLibrariesInSearch != on) {
            services.preferences().change(s -> s.includeLibrariesInSearch = on);
        }
    }

    /** Called when the scope or the libraries setting changed, in whichever window. */
    void onFilters(Runnable r) {
        onFilters.add(r);
    }

    void removeFilters(Runnable r) {
        onFilters.remove(r);
    }

    private void tell() {
        List.copyOf(onFilters).forEach(Runnable::run);
    }

    /** An empty search bar, as the user left it. */
    SearchRequest start() {
        return filtered(SearchRequest.EMPTY.withKind(SearchKind.of(settings.searchKind))
                .withNames(SearchHistory.names(settings), settings.poolDeclarations, settings.poolReferences));
    }

    SearchRequest filtered(SearchRequest r) {
        return r.withLibraries(settings.includeLibrariesInSearch).withScope(scope);
    }

    /** Keeps the chip for the next start. */
    void remember(SearchKind k) {
        if (!k.name().equals(settings.searchKind)) {
            services.preferences().change(s -> s.searchKind = k.name());
        }
    }

    /** Keeps what References looks for. */
    void rememberNames(SearchRequest r) {
        services.preferences().change(s -> {
            s.poolKinds = new ArrayList<>(r.names().stream().map(Enum::name).sorted().toList());
            s.poolDeclarations = r.declarations();
            s.poolReferences = r.references();
        });
    }

    /** A search worth coming back to. */
    void keep(SearchRequest r) {
        if (!r.isBlank()) {
            services.preferences().change(s -> history.add(r));
        }
    }

    // ------------------------------------------------------------------ results

    /** @param marks what was looked for, to select it; may be null */
    boolean open(Found f, Pattern marks, How how) {
        Optional<Entry> e = f.entry();
        if (e.isEmpty()) {
            hint(f.archive().name() + " is not open any more");
            return true;
        }
        return workbench.editors().open(e.get(), ResultPlaces.of(f, marks), how);
    }

    /** Finds the class, method or field a command is about and goes on with it, or says why there is none. */
    void symbol(Subject about, Consumer<Sym> then) {
        workbench.navigator().symbol(about, then, () -> hint(Symbols.NO_SYMBOL));
    }

    void hint(String text) {
        services.messages().hint(text);
    }

    void copy(String text) {
        Rows.copy(text);
        String line = text.lines().findFirst().orElse("");
        hint("Copied: " + (line.length() < text.length() ? line + " …" : line));
    }
}
