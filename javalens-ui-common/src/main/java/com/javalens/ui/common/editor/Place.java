package com.javalens.ui.common.editor;

import com.javalens.core.nav.Target;

import java.util.function.IntFunction;

/** Where to go in a file. A file that is still being read goes there when it is ready. */
public sealed interface Place {
    Place START = new Line(1, 1);

    /** A line of the text as it is shown, from 1. */
    record Line(int line, int column) implements Place {
        public Line(int line) {
            this(line, 1);
        }
    }

    /**
     * A line of the source the class was compiled from, as in a stack trace.
     *
     * @param name a name on the line to select, or null
     */
    record Original(int line, String name) implements Place {
        public Original(int line) {
            this(line, null);
        }
    }

    /**
     * A line that reads like this. The number says which one of several, and may be a little off:
     * the text could have been made by another engine or with other settings.
     *
     * @param text the line without its indentation
     * @param from part of the text to select, end exclusive; the same as {@code to} for none
     */
    record Text(int line, String text, int from, int to) implements Place {
        /**
         * The line, from 1, that has this text and is nearest to the number; the number when there is none.
         *
         * @param lineAt a line, counted from 0
         */
        public int find(int lines, IntFunction<String> lineAt) {
            String wanted = text.strip();
            for (int away = 0; away < lines && !wanted.isEmpty(); away++) {
                for (int i : new int[]{line - 1 - away, line - 1 + away}) {
                    if (i >= 0 && i < lines && lineAt.apply(i).strip().equals(wanted)) {
                        return i + 1;
                    }
                }
            }
            return Math.max(1, Math.min(line, lines));
        }
    }

    /** The line that declares something, with its name selected. */
    record Declaration(Target target) implements Place {
    }

    /**
     * As a file was left, to come back to the same picture.
     *
     * @param view   which view of it, for example "BYTECODE"
     * @param line   caret, from 1; in the hex view the number of the byte, from 1
     * @param top    line at the top edge, from 1
     * @param within how far that line is scrolled out, in rows
     */
    record Left(String view, int line, int column, int top, double within) implements Place {
    }

    /** The user would call both the same place; scrolling and moving within a line don't count. */
    static boolean same(Place a, Place b) {
        if (a instanceof Left x && b instanceof Left y) {
            return x.view.equals(y.view) && x.line == y.line;
        }
        return a.equals(b);
    }
}
