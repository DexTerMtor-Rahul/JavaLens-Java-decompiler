package com.javalens.ui.common.text;

import java.util.Arrays;
import java.util.BitSet;
import java.util.List;

/**
 * Which row of the screen shows which line. Rows and lines differ because collapsed blocks hide
 * lines and usage hints add rows that aren't in the source.
 */
public final class RowMap {
    private final int lines;
    private final int rows;
    /** Row to line, or {@code ~hint} for a hint row; null when every row is its line. */
    private final int[] rowLine;
    private final int[] lineRow;

    /**
     * @param hintLines line below each hint, ascending
     * @param folds     all folds, by first line
     * @param closed    indexes of the collapsed folds
     */
    public RowMap(int lines, int[] hintLines, List<Fold> folds, BitSet closed) {
        this.lines = lines;
        if (hintLines.length == 0 && closed.isEmpty()) {
            rows = lines;
            rowLine = null;
            lineRow = null;
            return;
        }
        int[] rl = new int[lines + hintLines.length];
        int[] lr = new int[lines];
        int row = 0;
        int h = 0;
        int f = closed.nextSetBit(0);
        int line = 0;
        while (line < lines) {
            while (h < hintLines.length && hintLines[h] <= line) {
                rl[row++] = ~h++;
            }
            lr[line] = row;
            rl[row] = line;
            // the block collapsed on this line hides what follows, with everything nested in it
            while (f >= 0 && folds.get(f).first() < line) {
                f = closed.nextSetBit(f + 1);
            }
            if (f >= 0 && folds.get(f).first() == line) {
                int last = Math.min(lines - 1, folds.get(f).last());
                while (line < last) {
                    lr[++line] = row;
                }
                while (h < hintLines.length && hintLines[h] <= line) {
                    h++; // hints inside the hidden lines
                }
            }
            row++;
            line++;
        }
        rows = row;
        rowLine = Arrays.copyOf(rl, row);
        lineRow = lr;
    }

    public int rows() {
        return rows;
    }

    public boolean isHint(int row) {
        return rowLine != null && rowLine[row] < 0;
    }

    /** Index of the hint shown on a hint row. */
    public int hint(int row) {
        return ~rowLine[row];
    }

    /** The line on a row; for a hint row the line below it. */
    public int line(int row) {
        if (rowLine == null) {
            return Math.max(0, Math.min(lines - 1, row));
        }
        int r = Math.max(0, Math.min(rows - 1, row));
        while (r < rows - 1 && rowLine[r] < 0) {
            r++;
        }
        return rowLine[r] < 0 ? lines - 1 : rowLine[r];
    }

    /** The row showing a line; a hidden line gives the row of the block it is collapsed into. */
    public int row(int line) {
        int l = Math.max(0, Math.min(lines - 1, line));
        return lineRow == null ? l : lineRow[l];
    }

    /** False when the line is inside a collapsed block. */
    public boolean isVisible(int line) {
        return lineRow == null || rowLine[lineRow[line]] == line;
    }
}
