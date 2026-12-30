package com.javalens.fx.features.editor;

import com.javalens.core.Settings;
import com.javalens.fx.components.code.CodeOptions;
import com.javalens.fx.components.code.LineNumbers;
import com.javalens.fx.theme.AppTheme;
import com.javalens.ui.common.editor.EditorPrefs;
import com.javalens.ui.common.platform.Services;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** How text looks in every editor: size, line numbers and what is shown around it. A change reaches all of them. */
final class EditorLook {
    private static final int LEAST = 8;
    private static final int MOST = 40;
    private static final int NORMAL = 13;

    private final Services services;
    private final Settings settings;
    private final List<Runnable> listeners = new ArrayList<>();

    EditorLook(Services services) {
        this.services = services;
        settings = services.lens().settings();
        AppTheme.follow(this, EditorLook::tell);
        services.preferences().follow(s -> List.of(EditorPrefs.of(s), s.editorFontSize), x -> tell());
    }

    /** Called when the look or the theme has changed. An editor takes its listener away when it closes. */
    void add(Runnable r) {
        listeners.add(r);
    }

    void remove(Runnable r) {
        listeners.remove(r);
    }

    private void tell() {
        List.copyOf(listeners).forEach(Runnable::run);
    }

    EditorPrefs prefs() {
        return EditorPrefs.of(settings);
    }

    CodeOptions options() {
        EditorPrefs p = prefs();
        return new CodeOptions(LineNumbers.valueOf(p.lineNumbers().toUpperCase(Locale.ROOT)), p.codeFolding(), p.indentGuides(), p.bracketPairs(),
                p.stickyScroll() ? p.stickyMaxLines() : 0, p.showMinimap(), p.hoverInfo() ? p.hoverDelayMs() : 0);
    }

    double fontSize() {
        return Math.max(LEAST, Math.min(MOST, settings.editorFontSize));
    }

    /** One step larger or smaller; 0 for the normal size. */
    void zoom(int step) {
        int size = step == 0 ? NORMAL : Math.max(LEAST, Math.min(MOST, settings.editorFontSize + step));
        if (size != settings.editorFontSize) {
            services.preferences().change(s -> s.editorFontSize = size);
        }
        services.messages().hint("Editor font size: " + size);
    }

    /** @param mode "both", "decompiled" or "original" */
    void setNumbers(String mode) {
        services.preferences().change(s -> s.lineNumbers = mode);
        services.messages().hint(switch (mode) {
            case "original" -> "Line numbers: original, as in stack traces";
            case "decompiled" -> "Line numbers: decompiled";
            default -> "Line numbers: original (dim) and decompiled";
        });
    }

    void nextNumbers() {
        setNumbers(EditorPrefs.nextLineNumberMode(prefs().lineNumbers()));
    }
}
