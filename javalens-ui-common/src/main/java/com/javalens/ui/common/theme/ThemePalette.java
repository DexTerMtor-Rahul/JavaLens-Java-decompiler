package com.javalens.ui.common.theme;

import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static com.javalens.ui.common.theme.ColorToken.*;

/**
 * The colours of one theme as RGB numbers, so both desktop UIs share them. Each theme must define
 * every {@link ColorToken}; a missing one fails at class initialisation. {@code ThemePaletteTest}
 * keeps the text and highlight pairs readable.
 */
public final class ThemePalette {
    private final String name;
    private final boolean dark;
    private final int[] rgb = new int[ColorToken.values().length];

    private ThemePalette(String name, boolean dark, Map<ColorToken, Integer> values) {
        this.name = name;
        this.dark = dark;
        for (ColorToken t : ColorToken.values()) {
            Integer v = values.get(t);
            if (v == null) {
                throw new IllegalStateException("Theme " + name + " does not define " + t);
            }
            rgb[t.ordinal()] = v;
        }
    }

    private static final class Builder {
        private final String name;
        private final boolean dark;
        private final Map<ColorToken, Integer> values = new EnumMap<>(ColorToken.class);

        Builder(String name, boolean dark) {
            this.name = name;
            this.dark = dark;
        }

        Builder set(ColorToken t, int rgb) {
            if (values.put(t, rgb) != null) {
                throw new IllegalStateException("Theme " + name + " defines " + t + " twice");
            }
            return this;
        }

        ThemePalette build() {
            return new ThemePalette(name, dark, values);
        }
    }

    /**
     * Midnight slate: blue-tinted slate surfaces (darkest chrome, panels and editor one step up,
     * popups one more), one blue accent and one amber family for every match. Syntax colours share
     * hues with {@link #LIGHT}.
     */
    public static final ThemePalette DARK = new Builder("Dark", true)
            .set(WINDOW_BG, 0x010409).set(PANEL_BG, 0x0D1117).set(EDITOR_BG, 0x0D1117).set(ELEVATED, 0x161B22)
            .set(HOVER, 0x1A2029).set(PRESSED, 0x21262D).set(BORDER, 0x30363D).set(BORDER_STRONG, 0x3D444D)
            .set(TEXT, 0xE6EDF3).set(TEXT_MUTED, 0x9198A1).set(TEXT_FAINT, 0x7D8590).set(TEXT_ON_ACCENT, 0xFFFFFF)
            .set(TEXT_MUTED_ON_SELECTION, 0xC9D1D9).set(ICON, 0xB5BDC7).set(ICON_ACTIVE, 0x58A6FF).set(ICON_MUTED, 0x7D8590)
            .set(ACCENT, 0x1F6FEB).set(ACCENT_HOVER, 0x388BFD).set(SELECTION, 0x1F4170).set(SELECTION_INACTIVE, 0x262C36)
            .set(INFO_BG, 0x121D2F).set(LINK, 0x58A6FF).set(MATCH_FG, 0xE3B341).set(MATCH_BG, 0x3B2E0A)
            .set(DIFF_BG, 0x122340).set(DIFF_MARKER, 0x388BFD).set(SUCCESS_FG, 0x3FB950).set(SUCCESS_BG, 0x0F2A1A)
            .set(WARN_FG, 0xD29922).set(WARN_BG, 0x2D2208).set(ERROR_FG, 0xF85149).set(ERROR_BG, 0x2A1215).set(SCROLL_THUMB, 0x30363D)
            .set(SCROLL_THUMB_HOVER, 0x484F58).set(PROGRESS_TRACK, 0x21262D).set(SYN_DEFAULT, 0xE6EDF3).set(SYN_KEYWORD, 0x6CB6FF)
            .set(SYN_STRING, 0xE3C178).set(SYN_NUMBER, 0x79E2F2).set(SYN_COMMENT, 0x9BA3AD).set(SYN_ANNOTATION, 0xF778BA)
            .set(SYN_FIELD, 0xF0A868).set(SYN_METHOD_DECL, 0xD2A8FF).set(SYN_TYPE, 0x7EE0C3).set(SYN_HINT, 0x959DA7)
            .set(SYN_CURRENT_LINE, 0x161B22).set(SYN_SELECTION, 0x264F78).set(SYN_LINE_NUMBER, 0x6E7681).set(SYN_LINE_NUMBER_CURRENT, 0xE6EDF3)
            .set(SYN_MARK_OCCURRENCE, 0x2B3A50).set(SYN_FIND_MATCH, 0x5A4512).set(SYN_FIND_MATCH_BORDER, 0xE3B341).set(SYN_TAB_LINE, 0x21262D)
            .set(BADGE_CLASS, 0x1F6FEB).set(BADGE_INTERFACE, 0x0F766E).set(BADGE_METHOD, 0x7C3AED).set(BADGE_FIELD, 0xC2410C)
            .set(BADGE_STRING, 0xA15C07).set(BADGE_OTHER, 0x4B5563).set(BADGE_ENUM, 0x0E7490).set(BADGE_ANNOTATION, 0xBE185D)
            .set(ON_BADGE, 0xFFFFFF)
            .build();

    /** The same family as {@link #DARK} on white: cool grey chrome, the same syntax hues, darker. */
    public static final ThemePalette LIGHT = new Builder("Light", false)
            .set(WINDOW_BG, 0xEFF2F5).set(PANEL_BG, 0xF6F8FA).set(EDITOR_BG, 0xFFFFFF).set(ELEVATED, 0xFFFFFF)
            .set(HOVER, 0xE9ECEF).set(PRESSED, 0xDDE3E9).set(BORDER, 0xD1D9E0).set(BORDER_STRONG, 0xB7C0CA)
            .set(TEXT, 0x1F2328).set(TEXT_MUTED, 0x59636E).set(TEXT_FAINT, 0x6E7781).set(TEXT_ON_ACCENT, 0xFFFFFF)
            .set(TEXT_MUTED_ON_SELECTION, 0x3D4651).set(ICON, 0x59636E).set(ICON_ACTIVE, 0x0969DA).set(ICON_MUTED, 0x818B98)
            .set(ACCENT, 0x0969DA).set(ACCENT_HOVER, 0x0550AE).set(SELECTION, 0xCCE0FF).set(SELECTION_INACTIVE, 0xE1E6EB)
            .set(INFO_BG, 0xDDF4FF).set(LINK, 0x0969DA).set(MATCH_FG, 0x7D4E00).set(MATCH_BG, 0xFFF1C2)
            .set(DIFF_BG, 0xE3EEFF).set(DIFF_MARKER, 0x0969DA).set(SUCCESS_FG, 0x1A7F37).set(SUCCESS_BG, 0xDAFBE1)
            .set(WARN_FG, 0x7D4E00).set(WARN_BG, 0xFFF1C2).set(ERROR_FG, 0xCF222E).set(ERROR_BG, 0xFFEBE9).set(SCROLL_THUMB, 0xC4CCD5)
            .set(SCROLL_THUMB_HOVER, 0xA8B2BD).set(PROGRESS_TRACK, 0xDDE3E9).set(SYN_DEFAULT, 0x1F2328).set(SYN_KEYWORD, 0x0550AE)
            .set(SYN_STRING, 0x7D5400).set(SYN_NUMBER, 0x1B7C83).set(SYN_COMMENT, 0x6E7781).set(SYN_ANNOTATION, 0xBF3989)
            .set(SYN_FIELD, 0x953800).set(SYN_METHOD_DECL, 0x8250DF).set(SYN_TYPE, 0x0A7A6A).set(SYN_HINT, 0x6E7781)
            .set(SYN_CURRENT_LINE, 0xF3F7FC).set(SYN_SELECTION, 0xB6D7FF).set(SYN_LINE_NUMBER, 0x8C959F).set(SYN_LINE_NUMBER_CURRENT, 0x1F2328)
            .set(SYN_MARK_OCCURRENCE, 0xE2E8F2).set(SYN_FIND_MATCH, 0xFFE79A).set(SYN_FIND_MATCH_BORDER, 0xC69026).set(SYN_TAB_LINE, 0xE1E6EB)
            .set(BADGE_CLASS, 0x0969DA).set(BADGE_INTERFACE, 0x0F766E).set(BADGE_METHOD, 0x7C3AED).set(BADGE_FIELD, 0xC2410C)
            .set(BADGE_STRING, 0xA15C07).set(BADGE_OTHER, 0x59636E).set(BADGE_ENUM, 0x0E7490).set(BADGE_ANNOTATION, 0xBE185D)
            .set(ON_BADGE, 0xFFFFFF)
            .build();

    public static final ThemePalette HIGH_CONTRAST = new Builder("High contrast", true)
            .set(WINDOW_BG, 0x000000).set(PANEL_BG, 0x000000).set(EDITOR_BG, 0x000000).set(ELEVATED, 0x0A0A0A)
            .set(HOVER, 0x1F1F1F).set(PRESSED, 0x2A2A2A).set(BORDER, 0xFFFFFF).set(BORDER_STRONG, 0xFFFFFF)
            .set(TEXT, 0xFFFFFF).set(TEXT_MUTED, 0xE0E0E0).set(TEXT_FAINT, 0xC0C0C0).set(TEXT_ON_ACCENT, 0x000000)
            .set(TEXT_MUTED_ON_SELECTION, 0xF0F0F0)
            .set(ICON, 0xFFFFFF).set(ICON_ACTIVE, 0x1AEBFF).set(ICON_MUTED, 0xC0C0C0)
            .set(ACCENT, 0x1AEBFF).set(ACCENT_HOVER, 0x7FF3FF).set(SELECTION, 0x0F3D82).set(SELECTION_INACTIVE, 0x303030)
            .set(INFO_BG, 0x0B2340).set(LINK, 0x1AEBFF)
            .set(MATCH_FG, 0xFFFF00).set(MATCH_BG, 0x5C4A00).set(DIFF_BG, 0x14305A).set(DIFF_MARKER, 0x1AEBFF)
            .set(SUCCESS_FG, 0x7DFF7D).set(SUCCESS_BG, 0x0B330B).set(WARN_FG, 0xFFD24D).set(WARN_BG, 0x4A3A00)
            .set(ERROR_FG, 0xFF6B6B).set(ERROR_BG, 0x3D0A0A)
            .set(SCROLL_THUMB, 0x8A8A8A).set(SCROLL_THUMB_HOVER, 0xC0C0C0).set(PROGRESS_TRACK, 0x333333)
            .set(SYN_DEFAULT, 0xFFFFFF).set(SYN_KEYWORD, 0xFFB86C).set(SYN_STRING, 0x7DFF7D).set(SYN_NUMBER, 0x4DDCFF)
            .set(SYN_COMMENT, 0xB0B0B0).set(SYN_ANNOTATION, 0xFFFF66).set(SYN_FIELD, 0xFF8CFF)
            .set(SYN_METHOD_DECL, 0x66B3FF).set(SYN_TYPE, 0x4DFFE0).set(SYN_HINT, 0xC0C0C0)
            .set(SYN_CURRENT_LINE, 0x1A1A1A).set(SYN_SELECTION, 0x1D4E9E).set(SYN_LINE_NUMBER, 0xB0B0B0)
            .set(SYN_LINE_NUMBER_CURRENT, 0xFFFFFF).set(SYN_MARK_OCCURRENCE, 0x303060)
            .set(SYN_FIND_MATCH, 0x5C4A00).set(SYN_FIND_MATCH_BORDER, 0xFFFF00).set(SYN_TAB_LINE, 0x505050)
            .set(BADGE_CLASS, 0x2F6FEB).set(BADGE_INTERFACE, 0x15803D).set(BADGE_METHOD, 0xC2410C)
            .set(BADGE_FIELD, 0x7C3AED).set(BADGE_STRING, 0xBE185D).set(BADGE_OTHER, 0x52525B)
            .set(BADGE_ENUM, 0xA16207).set(BADGE_ANNOTATION, 0x8A6A00).set(ON_BADGE, 0xFFFFFF)
            .build();

    /** Every theme, in the order menus and settings list them. */
    public static final List<ThemePalette> ALL = List.of(DARK, LIGHT, HIGH_CONTRAST);

    /** The theme of someone who has not chosen one; the same as in new {@code Settings}. */
    public static final ThemePalette DEFAULT = LIGHT;

    /** The theme saved under a name in the settings; the default one when it is unknown. */
    public static ThemePalette byName(String name) {
        if (name == null) {
            return DEFAULT;
        }
        return switch (name.toLowerCase(Locale.ROOT)) {
            case "dark" -> DARK;
            case "light" -> LIGHT;
            case "high contrast", "high-contrast", "hc" -> HIGH_CONTRAST;
            default -> DEFAULT;
        };
    }

    /** Stable name for the settings file. */
    public String id() {
        return this == LIGHT ? "light" : this == HIGH_CONTRAST ? "high-contrast" : "dark";
    }

    /** Name for people. */
    public String name() {
        return name;
    }

    public boolean dark() {
        return dark;
    }

    /** {@code 0xRRGGBB}. */
    public int rgb(ColorToken t) {
        return rgb[t.ordinal()];
    }

    /** {@code #RRGGBB}. */
    public String hex(ColorToken t) {
        return hex(rgb(t));
    }

    public static String hex(int rgb) {
        return String.format("#%06X", rgb & 0xFFFFFF);
    }

    @Override
    public String toString() {
        return name;
    }
}
