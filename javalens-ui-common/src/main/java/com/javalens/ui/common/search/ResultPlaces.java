package com.javalens.ui.common.search;

import com.javalens.core.SourceDocument;
import com.javalens.core.nav.DeclarationFinder;
import com.javalens.core.nav.Target;
import com.javalens.ui.common.editor.Place;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Where a result is: the place an editor opens at, and the line a preview shows. */
public final class ResultPlaces {
    private ResultPlaces() {
    }

    /**
     * The place to open the file of a result at, or null for its start.
     *
     * @param marks what was looked for, to select it on the line; may be null
     */
    public static Place of(Found f, Pattern marks) {
        if (f.isSymbol() && f.outer() != null || f.isDeclaration() && f.sym() != null && f.outer() != null) {
            return new Place.Declaration(Target.of(f.sym()));
        }
        int line = f.isShownLine() && f.shownLine() == 0 ? f.line() : f.shownLine();
        if (line > 0) {
            int[] part = part(f, marks);
            return new Place.Text(line, f.text(), part[0], part[1]);
        }
        if (f.outer() != null && f.line() > 0) {
            return new Place.Original(f.line(), f.mark());
        }
        return f.outer() != null && f.sym() != null && !f.isLiteral() ? new Place.Declaration(Target.of(f.sym())) : null;
    }

    /** The part of {@link Found#text} to select: the first match. */
    private static int[] part(Found f, Pattern marks) {
        if (f.ranges().length > 1 && f.text().equals(f.ownText())) {
            return new int[]{f.ranges()[0], f.ranges()[1]};
        }
        if (f.mark() != null) {
            int at = f.text().indexOf(f.mark());
            if (at >= 0) {
                return new int[]{at, at + f.mark().length()};
            }
        }
        Matcher m = marks == null ? null : marks.matcher(f.text());
        return m != null && m.find() ? new int[]{m.start(), m.end()} : new int[]{0, 0};
    }

    /**
     * The line of a decompiled class that shows a result, from 1. It reads the whole text when the
     * result is a declaration, so it is for the background.
     */
    public static int lineIn(SourceDocument d, Found f, Pattern marks) {
        Place p = of(f, marks);
        if (p instanceof Place.Text t) {
            String[] lines = d.lines();
            return t.find(lines.length, i -> lines[i]);
        }
        if (p instanceof Place.Original o) {
            return Math.max(1, d.lineMap().isEmpty() ? 1 : d.lineMap().outputLineOf(o.line()));
        }
        if (p instanceof Place.Declaration x) {
            Target t = x.target();
            int line = DeclarationFinder.find(d, t.internalName(), t.memberName(), t.memberDesc(), t.sym() == null ? 0 : t.sym().line());
            return Math.max(1, line > 0 || t.memberName() == null ? line : DeclarationFinder.find(d, t.internalName(), null, null, 0));
        }
        return 1;
    }
}
