package com.javalens.ui.common.text;

/**
 * A block that can be collapsed. The first line stays visible; lines {@code first + 1} to {@code last} hide.
 *
 * @param first line that stays (0-based)
 * @param last  last hidden line
 * @param kind  what the block is
 * @param depth nesting depth among folds, 0 for the outermost
 */
public record Fold(int first, int last, Kind kind, int depth) {
    public enum Kind { BLOCK, IMPORTS, COMMENT }
}
