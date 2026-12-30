package com.javalens.fx.components.code;

/**
 * What a {@link CodeView} shows besides the text.
 *
 * @param stickyLines most first lines of enclosing blocks pinned to the top; 0 for none
 * @param restMs      how long the pointer rests before {@link CodeView#setOnRest} is told; 0 for never
 */
public record CodeOptions(LineNumbers numbers, boolean folding, boolean indentGuides, boolean bracketPairs, int stickyLines,
                          boolean minimap, int restMs) {
    public static final CodeOptions PLAIN = new CodeOptions(LineNumbers.DECOMPILED, true, true, true, 0, false, 0);
}
