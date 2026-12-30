package com.javalens.ui.common.editor;

import com.javalens.core.SourceDocument;
import com.javalens.core.nav.DeclarationFinder;
import com.javalens.index.Flags;
import com.javalens.index.Signatures;
import com.javalens.index.Sym;
import com.javalens.index.SymbolKind;
import com.javalens.index.WorkspaceIndex;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/** The types and members a class file declares and the line each one is on, in the order of the source. */
public record Members(List<Line> lines) {
    public static final Members NONE = new Members(List.of());

    /** @param line line in the shown text, from 1 */
    public record Line(Sym sym, int line) {
    }

    /** Reads the index and looks for each declaration in the text; not for the UI thread. */
    public static Members find(WorkspaceIndex index, SourceDocument d) {
        List<Sym> types = new ArrayList<>();
        index.archives().stream().filter(ia -> ia.archive() == d.archive())
                .flatMap(ia -> Arrays.stream(ia.segment().typeSymbols()).mapToObj(id -> new Sym(ia, id)))
                .filter(s -> s.owner().equals(d.internalName()) || s.owner().startsWith(d.internalName() + "$"))
                .filter(s -> !s.segment().isHidden(s.id())).forEach(types::add);
        if (types.isEmpty()) {
            index.findType(d.internalName()).ifPresent(types::add); // its archive was opened again meanwhile
        }
        List<Line> found = new ArrayList<>();
        for (Sym type : types) {
            int at = DeclarationFinder.find(d, type.owner(), null, null, 0);
            if (at > 0) {
                found.add(new Line(type, at));
            }
            for (Sym m : index.members(type)) {
                int line = Flags.has(m.flags(), Flags.HIDDEN) ? 0 : DeclarationFinder.find(d, m.owner(), m.jvmName(), m.desc(), m.line());
                if (line > 0) {
                    found.add(new Line(m, line));
                }
            }
        }
        found.sort(Comparator.comparingInt(Line::line));
        return new Members(List.copyOf(found));
    }

    /** The declaration nearest above a line, or null. */
    public Line at(int line) {
        Line best = null;
        for (Line m : lines) {
            if (m.line() <= line && (best == null || m.line() >= best.line())) {
                best = m;
            }
        }
        return best;
    }

    /** What a line declares, when that is one thing; else null. */
    public Sym declaredOn(int line) {
        List<Sym> all = lines.stream().filter(m -> m.line() == line).map(Line::sym).toList();
        return all.size() == 1 ? all.get(0) : null;
    }

    /** The member declared on a line with a name; gives the right one of several overloads. */
    public Sym declared(int line, String name) {
        for (Line m : lines) {
            Sym s = m.sym();
            if (m.line() == line && (s.name().equals(name) || s.kind() == SymbolKind.CONSTRUCTOR && Signatures.simpleTypeName(s.owner()).equals(name))) {
                return s;
            }
        }
        return null;
    }
}
