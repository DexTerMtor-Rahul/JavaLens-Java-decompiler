package com.javalens.core;

import com.javalens.api.decompile.LineMap;

import java.util.ArrayList;
import java.util.List;

/**
 * Pads decompiled code with blank lines so that code sits on its original line numbers, as
 * JD-GUI's "realign line numbers" does: line 88 of a stack trace is then line 88 of the editor.
 *
 * <p>Code can only move down. When a mapped line is above its original line, blank lines are
 * inserted before it, or before the declaration lines attached to it (a signature, annotations,
 * a comment), so a method keeps its header. When code comes out of order (a lambda body, a field
 * initialiser moved into a constructor) it stays where it is. Runs in O(lines).
 */
public final class LineRealigner {
    /** No single gap is padded beyond this; a wildly off line number must not flood the editor. */
    static final int MAX_GAP = 2000;

    /** The realigned text and its line map. */
    public record Result(String text, LineMap lineMap, int padded) {
    }

    private LineRealigner() {
    }

    public static Result realign(String text, LineMap map) {
        if (map == null || map.isEmpty()) {
            return new Result(text, map, 0);
        }
        String[] lines = text.split("\n", -1);
        List<String> out = new ArrayList<>(lines.length * 2);
        List<Integer> orig = new ArrayList<>(lines.length * 2);
        int padded = 0;
        for (int i = 0; i < lines.length; i++) {
            int o = map.originalLineOf(i + 1);
            if (o > 0) {
                int at = out.size() + 1; // where this line would land
                int gap = o - at;
                if (gap > 0 && gap <= MAX_GAP) {
                    // Insert above the declaration lines attached to this one.
                    int insert = out.size();
                    while (insert > 0 && orig.get(insert - 1) == 0 && !out.get(insert - 1).isBlank()) {
                        insert--;
                    }
                    for (int k = 0; k < gap; k++) {
                        out.add(insert, "");
                        orig.add(insert, 0);
                    }
                    padded += gap;
                }
            }
            out.add(lines[i]);
            orig.add(o);
        }
        int[] arr = new int[orig.size()];
        for (int i = 0; i < arr.length; i++) {
            arr[i] = orig.get(i);
        }
        return new Result(String.join("\n", out), new LineMap(arr), padded);
    }
}
