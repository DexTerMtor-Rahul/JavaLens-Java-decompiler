package com.javalens.ui.common.theme;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static com.javalens.ui.common.theme.ColorToken.*;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Keeps every theme readable: WCAG contrast for text, syntax colours on each editor highlight
 * (selection, find match, current line, occurrences, diff), badges and controls. Failures list
 * every pair at once, with the measured ratio.
 */
class ThemePaletteTest {

    static Stream<ThemePalette> palettes() {
        return ThemePalette.ALL.stream();
    }

    /** WCAG 2.x relative luminance. */
    static double luminance(int c) {
        return 0.2126 * channel((c >> 16 & 0xFF)) + 0.7152 * channel((c >> 8 & 0xFF)) + 0.0722 * channel((c & 0xFF));
    }

    private static double channel(int v) {
        double s = v / 255.0;
        return s <= 0.03928 ? s / 12.92 : Math.pow((s + 0.055) / 1.055, 2.4);
    }

    static double contrast(int a, int b) {
        double la = luminance(a);
        double lb = luminance(b);
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }

    private static final class Check {
        final ThemePalette p;
        final List<String> failures = new ArrayList<>();

        Check(ThemePalette p) {
            this.p = p;
        }

        void min(String what, int fg, int bg, double ratio) {
            double c = contrast(fg, bg);
            if (c < ratio) {
                failures.add(String.format("%s: %s on %s is %.2f:1, needs %.1f:1", what, ThemePalette.hex(fg), ThemePalette.hex(bg),
                        c, ratio));
            }
        }

        void distinct(String what, int a, int b, double minDistance) {
            double d = Math.sqrt(Math.pow((a >> 16 & 0xFF) - (b >> 16 & 0xFF), 2) + Math.pow((a >> 8 & 0xFF) - (b >> 8 & 0xFF), 2)
                    + Math.pow((a & 0xFF) - (b & 0xFF), 2));
            if (d < minDistance) {
                failures.add(String.format("%s: %s and %s are too alike (distance %.0f, needs %.0f)", what, ThemePalette.hex(a),
                        ThemePalette.hex(b), d, minDistance));
            }
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("palettes")
    void textIsReadableOnEverySurface(ThemePalette p) {
        Check c = new Check(p);
        Map<String, Integer> surfaces = Map.of("window", p.rgb(WINDOW_BG), "panel", p.rgb(PANEL_BG), "editor", p.rgb(EDITOR_BG),
                "elevated", p.rgb(ELEVATED), "hover", p.rgb(HOVER));
        surfaces.forEach((name, bg) -> {
            c.min("text on " + name, p.rgb(TEXT), bg, 4.5);
            c.min("muted text on " + name, p.rgb(TEXT_MUTED), bg, 4.5);
            c.min("faint text on " + name, p.rgb(TEXT_FAINT), bg, 3.0);
        });
        c.min("text on selection", p.rgb(TEXT), p.rgb(SELECTION), 4.5);
        c.min("muted text on selection", p.rgb(TEXT_MUTED_ON_SELECTION), p.rgb(SELECTION), 4.5);
        c.min("text on inactive selection", p.rgb(TEXT), p.rgb(SELECTION_INACTIVE), 4.5);
        c.min("text on accent", p.rgb(TEXT_ON_ACCENT), p.rgb(ACCENT), 4.5);
        c.min("link on panel", p.rgb(LINK), p.rgb(PANEL_BG), 4.5);
        c.min("link on editor", p.rgb(LINK), p.rgb(EDITOR_BG), 4.5);
        c.min("match on panel", p.rgb(MATCH_FG), p.rgb(PANEL_BG), 4.5);
        c.min("match on selection", p.rgb(MATCH_FG), p.rgb(SELECTION), 3.0);
        c.min("match on match background", p.rgb(MATCH_FG), p.rgb(MATCH_BG), 4.5);
        c.min("success", p.rgb(SUCCESS_FG), p.rgb(SUCCESS_BG), 4.5);
        c.min("warning", p.rgb(WARN_FG), p.rgb(WARN_BG), 4.5);
        c.min("error on panel", p.rgb(ERROR_FG), p.rgb(PANEL_BG), 4.5);
        c.min("error", p.rgb(ERROR_FG), p.rgb(ERROR_BG), 4.5);
        c.min("text on error background", p.rgb(TEXT), p.rgb(ERROR_BG), 4.5);
        c.min("text on info background", p.rgb(TEXT), p.rgb(INFO_BG), 4.5);
        c.min("text on warning background", p.rgb(TEXT), p.rgb(WARN_BG), 4.5);
        c.min("text on success background", p.rgb(TEXT), p.rgb(SUCCESS_BG), 4.5);
        c.min("focus ring on panel", p.rgb(ACCENT), p.rgb(PANEL_BG), 3.0);
        c.min("focus ring on popup", p.rgb(ACCENT), p.rgb(ELEVATED), 3.0);
        assertThat(c.failures).as(p.name()).isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("palettes")
    void syntaxColoursStayReadableOnEveryHighlight(ThemePalette p) {
        Check c = new Check(p);
        Map<String, Integer> tokens = Map.of("default", p.rgb(SYN_DEFAULT), "keyword", p.rgb(SYN_KEYWORD), "string", p.rgb(SYN_STRING),
                "number", p.rgb(SYN_NUMBER), "comment", p.rgb(SYN_COMMENT), "annotation", p.rgb(SYN_ANNOTATION), "field",
                p.rgb(SYN_FIELD), "method", p.rgb(SYN_METHOD_DECL), "type", p.rgb(SYN_TYPE));
        Map<String, Integer> highlights = Map.of("selection", p.rgb(SYN_SELECTION), "find match", p.rgb(SYN_FIND_MATCH),
                "current line", p.rgb(SYN_CURRENT_LINE), "occurrence", p.rgb(SYN_MARK_OCCURRENCE), "diff", p.rgb(DIFF_BG));
        tokens.forEach((name, fg) -> {
            c.min(name + " on editor", fg, p.rgb(EDITOR_BG), 4.5);
            highlights.forEach((hl, bg) -> c.min(name + " on " + hl, fg, bg, 3.0));
        });
        c.min("hint on editor", p.rgb(SYN_HINT), p.rgb(EDITOR_BG), 4.5);
        c.min("hint on selection", p.rgb(SYN_HINT), p.rgb(SYN_SELECTION), 3.0);
        c.min("hint on find match", p.rgb(SYN_HINT), p.rgb(SYN_FIND_MATCH), 2.5);
        c.min("line number", p.rgb(SYN_LINE_NUMBER), p.rgb(EDITOR_BG), 3.0);
        c.min("current line number", p.rgb(SYN_LINE_NUMBER_CURRENT), p.rgb(EDITOR_BG), 4.5);
        // A find match must be visible on its own and different from a selection.
        c.min("find match vs editor", p.rgb(SYN_FIND_MATCH), p.rgb(EDITOR_BG), 1.15);
        c.distinct("find match vs selection", p.rgb(SYN_FIND_MATCH), p.rgb(SYN_SELECTION), 60);
        // Selected text must stand out from the editor, the current line and occurrence marks.
        c.min("selection vs editor", p.rgb(SYN_SELECTION), p.rgb(EDITOR_BG), 1.4);
        c.min("selection vs current line", p.rgb(SYN_SELECTION), p.rgb(SYN_CURRENT_LINE), 1.3);
        c.distinct("selection vs occurrence", p.rgb(SYN_SELECTION), p.rgb(SYN_MARK_OCCURRENCE), 40);
        c.min("occurrence vs editor", p.rgb(SYN_MARK_OCCURRENCE), p.rgb(EDITOR_BG), 1.1);
        assertThat(c.failures).as(p.name()).isEmpty();
    }

    @Test
    void lightIsTheThemeOfTheFirstStart() {
        assertThat(ThemePalette.DEFAULT).isSameAs(ThemePalette.LIGHT);
        assertThat(ThemePalette.byName(new com.javalens.core.Settings().theme)).isSameAs(ThemePalette.DEFAULT);
        assertThat(ThemePalette.byName(null)).isSameAs(ThemePalette.DEFAULT);
        assertThat(ThemePalette.byName("no such theme")).isSameAs(ThemePalette.DEFAULT);
        ThemePalette.ALL.forEach(p -> assertThat(ThemePalette.byName(p.id())).as("a saved theme is kept").isSameAs(p));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("palettes")
    void badgesIconsAndControlsAreDistinct(ThemePalette p) {
        Check c = new Check(p);
        Map<String, Integer> badges = Map.of("class", p.rgb(BADGE_CLASS), "interface", p.rgb(BADGE_INTERFACE), "method",
                p.rgb(BADGE_METHOD), "field", p.rgb(BADGE_FIELD), "string", p.rgb(BADGE_STRING), "other", p.rgb(BADGE_OTHER), "enum",
                p.rgb(BADGE_ENUM), "annotation", p.rgb(BADGE_ANNOTATION));
        badges.forEach((name, bg) -> c.min(name + " badge letter", p.rgb(ON_BADGE), bg, 4.5));
        c.distinct("interface vs string badge", p.rgb(BADGE_INTERFACE), p.rgb(BADGE_STRING), 80);
        c.distinct("class vs interface badge", p.rgb(BADGE_CLASS), p.rgb(BADGE_INTERFACE), 80);
        c.min("icon on panel", p.rgb(ICON), p.rgb(PANEL_BG), 3.0);
        c.min("active icon on panel", p.rgb(ICON_ACTIVE), p.rgb(PANEL_BG), 3.0);
        c.min("muted icon on panel", p.rgb(ICON_MUTED), p.rgb(PANEL_BG), 3.0);
        c.min("accent on panel", p.rgb(ACCENT), p.rgb(PANEL_BG), 3.0);
        c.min("border vs panel", p.rgb(BORDER), p.rgb(PANEL_BG), 1.2);
        c.min("hover vs panel", p.rgb(HOVER), p.rgb(PANEL_BG), 1.1);
        c.distinct("hover vs inactive selection", p.rgb(HOVER), p.rgb(SELECTION_INACTIVE), 8);
        c.distinct("hover vs selection", p.rgb(HOVER), p.rgb(SELECTION), 30);
        assertThat(c.failures).as(p.name()).isEmpty();
    }
}
