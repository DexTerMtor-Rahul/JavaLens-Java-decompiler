package com.javalens.ui.theme;

import com.javalens.ui.common.theme.ColorToken;
import com.javalens.ui.common.theme.ThemePalette;

import java.awt.Color;

import static com.javalens.ui.common.theme.ColorToken.*;

/**
 * {@link ThemePalette} as Swing colours. Every component reads colours from here (or from
 * UIManager keys set from here), so Dark, Light and High contrast are one switch.
 */
public final class Palette {
    public static final Palette DARK = new Palette(ThemePalette.DARK);
    public static final Palette LIGHT = new Palette(ThemePalette.LIGHT);
    public static final Palette HIGH_CONTRAST = new Palette(ThemePalette.HIGH_CONTRAST);

    private final ThemePalette theme;
    private final Color[] colors = new Color[ColorToken.values().length];

    private Palette(ThemePalette theme) {
        this.theme = theme;
        for (ColorToken t : ColorToken.values()) {
            colors[t.ordinal()] = new Color(theme.rgb(t));
        }
    }

    public static Palette byName(String name) {
        ThemePalette t = ThemePalette.byName(name);
        return t == ThemePalette.LIGHT ? LIGHT : t == ThemePalette.HIGH_CONTRAST ? HIGH_CONTRAST : DARK;
    }

    public String id() {
        return theme.id();
    }

    public String name() {
        return theme.name();
    }

    public boolean dark() {
        return theme.dark();
    }

    public Color get(ColorToken t) {
        return colors[t.ordinal()];
    }

    public static String hex(Color c) {
        return String.format("#%02X%02X%02X", c.getRed(), c.getGreen(), c.getBlue());
    }

    @Override
    public String toString() {
        return theme.name();
    }

    // ------------------------------------------------------------------ surfaces

    public Color windowBg() {
        return get(WINDOW_BG);
    }

    public Color panelBg() {
        return get(PANEL_BG);
    }

    public Color editorBg() {
        return get(EDITOR_BG);
    }

    /** Popups, menus, dialogs and tooltips: one step above the surfaces they float over. */
    public Color elevated() {
        return get(ELEVATED);
    }

    public Color hover() {
        return get(HOVER);
    }

    public Color pressed() {
        return get(PRESSED);
    }

    public Color border() {
        return get(BORDER);
    }

    public Color borderStrong() {
        return get(BORDER_STRONG);
    }

    // ------------------------------------------------------------------ text and icons

    public Color text() {
        return get(TEXT);
    }

    public Color textMuted() {
        return get(TEXT_MUTED);
    }

    /** Decorative or disabled text (timestamps, separators); never for content people must read. */
    public Color textFaint() {
        return get(TEXT_FAINT);
    }

    public Color textOnAccent() {
        return get(TEXT_ON_ACCENT);
    }

    /** Secondary text on a selected row; stays readable on {@link #selection()}. */
    public Color textMutedOnSelection() {
        return get(TEXT_MUTED_ON_SELECTION);
    }

    public Color icon() {
        return get(ICON);
    }

    public Color iconActive() {
        return get(ICON_ACTIVE);
    }

    public Color iconMuted() {
        return get(ICON_MUTED);
    }

    // ------------------------------------------------------------------ accent and selection

    public Color accent() {
        return get(ACCENT);
    }

    public Color accentHover() {
        return get(ACCENT_HOVER);
    }

    public Color selection() {
        return get(SELECTION);
    }

    public Color selectionInactive() {
        return get(SELECTION_INACTIVE);
    }

    public Color infoBg() {
        return get(INFO_BG);
    }

    public Color link() {
        return get(LINK);
    }

    public Color matchFg() {
        return get(MATCH_FG);
    }

    public Color matchBg() {
        return get(MATCH_BG);
    }

    public Color diffBg() {
        return get(DIFF_BG);
    }

    public Color diffMarker() {
        return get(DIFF_MARKER);
    }

    public Color successFg() {
        return get(SUCCESS_FG);
    }

    public Color successBg() {
        return get(SUCCESS_BG);
    }

    public Color warnFg() {
        return get(WARN_FG);
    }

    public Color warnBg() {
        return get(WARN_BG);
    }

    public Color errorFg() {
        return get(ERROR_FG);
    }

    public Color scrollThumb() {
        return get(SCROLL_THUMB);
    }

    public Color scrollThumbHover() {
        return get(SCROLL_THUMB_HOVER);
    }

    public Color progressTrack() {
        return get(PROGRESS_TRACK);
    }

    // ------------------------------------------------------------------ syntax and editor

    public Color synDefault() {
        return get(SYN_DEFAULT);
    }

    public Color synKeyword() {
        return get(SYN_KEYWORD);
    }

    public Color synString() {
        return get(SYN_STRING);
    }

    public Color synNumber() {
        return get(SYN_NUMBER);
    }

    public Color synComment() {
        return get(SYN_COMMENT);
    }

    public Color synAnnotation() {
        return get(SYN_ANNOTATION);
    }

    public Color synField() {
        return get(SYN_FIELD);
    }

    public Color synMethodDecl() {
        return get(SYN_METHOD_DECL);
    }

    public Color synType() {
        return get(SYN_TYPE);
    }

    /** Code-vision hint lines ("3 usages · overrides …"). */
    public Color synHint() {
        return get(SYN_HINT);
    }

    public Color synCurrentLine() {
        return get(SYN_CURRENT_LINE);
    }

    public Color synSelection() {
        return get(SYN_SELECTION);
    }

    public Color synLineNumber() {
        return get(SYN_LINE_NUMBER);
    }

    public Color synLineNumberCurrent() {
        return get(SYN_LINE_NUMBER_CURRENT);
    }

    public Color synMarkOccurrence() {
        return get(SYN_MARK_OCCURRENCE);
    }

    /** Background of every find match ("mark all"); syntax colours stay readable on it. */
    public Color synFindMatch() {
        return get(SYN_FIND_MATCH);
    }

    public Color synFindMatchBorder() {
        return get(SYN_FIND_MATCH_BORDER);
    }

    /** Indent guides. */
    public Color synTabLine() {
        return get(SYN_TAB_LINE);
    }

    // ------------------------------------------------------------------ kind badges

    public Color badgeClass() {
        return get(BADGE_CLASS);
    }

    public Color badgeInterface() {
        return get(BADGE_INTERFACE);
    }

    public Color badgeMethod() {
        return get(BADGE_METHOD);
    }

    public Color badgeField() {
        return get(BADGE_FIELD);
    }

    public Color badgeString() {
        return get(BADGE_STRING);
    }

    public Color badgeOther() {
        return get(BADGE_OTHER);
    }

    public Color badgeEnum() {
        return get(BADGE_ENUM);
    }

    public Color badgeAnnotation() {
        return get(BADGE_ANNOTATION);
    }

    /** Letter colour on kind badges. */
    public Color onBadge() {
        return get(ON_BADGE);
    }
}
