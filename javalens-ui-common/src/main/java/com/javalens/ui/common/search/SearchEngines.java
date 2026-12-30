package com.javalens.ui.common.search;

import com.javalens.api.vfs.Archive;
import com.javalens.core.InstructionSearch;
import com.javalens.core.JavaLens;
import com.javalens.core.TextSearch;
import com.javalens.index.IndexedArchive;
import com.javalens.index.Sym;
import com.javalens.index.SymbolKind;
import com.javalens.index.Usage;
import com.javalens.index.WorkspaceIndex;
import com.javalens.index.query.ConstantPoolSearch;
import com.javalens.index.query.Query;
import com.javalens.index.query.SearchOptions;
import com.javalens.index.query.SearchResult;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

/** The searches of the engine, one method each. All of them block, and end early when {@code stop} says so. */
public interface SearchEngines {
    /** Names of types, members and files, and texts in classes and files. */
    SearchResult names(Query q, SearchOptions o, BooleanSupplier stop);

    /** Everything of some kinds, when there is no text to look for. */
    WorkspaceIndex.Listing all(Set<SymbolKind> kinds, SearchOptions o, BooleanSupplier stop);

    TextSearch.Summary code(TextSearch.Options o, TextSearch.Sink sink, BooleanSupplier stop);

    ConstantPoolSearch.Summary references(String pattern, Set<ConstantPoolSearch.Kind> kinds, boolean declarations, boolean references,
                                          SearchOptions o, BooleanSupplier stop, ConstantPoolSearch.Sink sink);

    InstructionSearch.Summary bytecode(String pattern, SearchOptions o, BooleanSupplier stop, InstructionSearch.Sink<InstructionSearch.Hit> sink);

    InstructionSearch.Summary rules(Map<String, String> rules, SearchOptions o, BooleanSupplier stop, InstructionSearch.Sink<InstructionSearch.Finding> sink);

    List<Usage> usages(Sym target, BooleanSupplier stop);

    /** The first archive with {@code text} in its name, or null. For {@code in:}. */
    Archive archiveNamed(String text);

    static SearchEngines of(JavaLens lens) {
        return new SearchEngines() {
            private WorkspaceIndex index() {
                return lens.workspace().index();
            }

            @Override
            public SearchResult names(Query q, SearchOptions o, BooleanSupplier stop) {
                return index().search(q, o, stop);
            }

            @Override
            public WorkspaceIndex.Listing all(Set<SymbolKind> kinds, SearchOptions o, BooleanSupplier stop) {
                return index().allOfKind(kinds, o, stop);
            }

            @Override
            public TextSearch.Summary code(TextSearch.Options o, TextSearch.Sink sink, BooleanSupplier stop) {
                return new TextSearch(lens).run(o, sink, stop);
            }

            @Override
            public ConstantPoolSearch.Summary references(String pattern, Set<ConstantPoolSearch.Kind> kinds, boolean declarations, boolean references,
                                                         SearchOptions o, BooleanSupplier stop, ConstantPoolSearch.Sink sink) {
                return ConstantPoolSearch.run(index(), pattern, kinds, declarations, references, o, stop, sink);
            }

            @Override
            public InstructionSearch.Summary bytecode(String pattern, SearchOptions o, BooleanSupplier stop, InstructionSearch.Sink<InstructionSearch.Hit> sink) {
                return InstructionSearch.search(index().archives(), pattern, o, stop, sink);
            }

            @Override
            public InstructionSearch.Summary rules(Map<String, String> rules, SearchOptions o, BooleanSupplier stop,
                                                   InstructionSearch.Sink<InstructionSearch.Finding> sink) {
                return InstructionSearch.scanRules(index().archives(), rules, o, stop, sink);
            }

            @Override
            public List<Usage> usages(Sym target, BooleanSupplier stop) {
                return lens.usages().usages(target, stop);
            }

            @Override
            public Archive archiveNamed(String text) {
                String wanted = text.toLowerCase(java.util.Locale.ROOT);
                return index().archives().stream().map(IndexedArchive::archive)
                        .filter(a -> a.name().toLowerCase(java.util.Locale.ROOT).contains(wanted)).findFirst().orElse(null);
            }
        };
    }
}
