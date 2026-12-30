package com.javalens.ui.common.editor;

import com.javalens.core.Settings;

import java.util.List;

/** The editor part of the settings, with values that make sense. */
public record EditorPrefs(boolean codeFolding, boolean foldImports, boolean indentGuides, boolean bracketPairs,
                          boolean stickyScroll, int stickyMaxLines, boolean showMinimap, boolean hoverInfo, int hoverDelayMs,
                          String lineNumbers) {
    private static final List<String> MODES = List.of("decompiled", "original", "both");

    public static EditorPrefs of(Settings s) {
        return new EditorPrefs(s.codeFolding, s.foldImports, s.indentGuides, s.bracketPairs, s.stickyScroll,
                Math.max(1, Math.min(6, s.stickyMaxLines)), s.showMinimap, s.hoverInfo,
                Math.max(150, Math.min(3000, s.hoverDelayMs)),
                MODES.contains(s.lineNumbers) ? s.lineNumbers : "both");
    }

    public boolean showOriginal() {
        return !"decompiled".equals(lineNumbers);
    }

    public boolean showDecompiled() {
        return !"original".equals(lineNumbers);
    }

    /** Next way to number lines: both → decompiled → original → both. */
    public static String nextLineNumberMode(String mode) {
        return switch (mode) {
            case "both" -> "decompiled";
            case "decompiled" -> "original";
            default -> "both";
        };
    }
}
