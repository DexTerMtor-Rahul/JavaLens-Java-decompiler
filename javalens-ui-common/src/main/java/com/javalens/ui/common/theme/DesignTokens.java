package com.javalens.ui.common.theme;

/**
 * Sizes every screen is built from, in pixels at 100% scaling. Screens never type a size of their
 * own: they use a component, and components use these.
 */
public final class DesignTokens {
    private DesignTokens() {
    }

    // spacing
    public static final int SPACE_1 = 4;
    public static final int SPACE_2 = 8;
    public static final int SPACE_3 = 12;
    public static final int SPACE_4 = 16;
    public static final int SPACE_6 = 24;

    // text
    public static final int FONT_CAPTION = 12;
    public static final int FONT_BODY = 13;
    public static final int FONT_TITLE = 14;
    public static final int FONT_DIALOG = 16;
    public static final int FONT_PAGE = 20;

    // corners, as real radii
    public static final int RADIUS_ROW = 6;
    public static final int RADIUS_CONTROL = 8;
    public static final int RADIUS_POPUP = 12;

    // heights
    /** Menu row, tabs, panel headers. */
    public static final int BAR = 36;
    /** Rows, buttons and fields. */
    public static final int ROW = 28;
    public static final int ROW_COMPACT = 24;
    public static final int STATUS_BAR = 24;

    // icons
    /** Close marks and arrows inside rows and tabs. */
    public static final int ICON_SMALL = 12;
    public static final int ICON = 16;
    /** Activity bar. */
    public static final int ICON_BAR = 18;
    /** Cards and empty states. */
    public static final int ICON_CARD = 20;

    /** Fade of popups and toasts, in milliseconds. */
    public static final int FADE_MS = 120;
    /** A wait shorter than this shows nothing; a longer one says what is loading. */
    public static final int LOADING_DELAY_MS = 200;
    /** How long the pointer rests before a tooltip shows. */
    public static final int TOOLTIP_DELAY_MS = 500;
    /** How long a toast stays; it waits while the pointer is on it. */
    public static final int TOAST_MS = 5000;
    /** How long a message stays in the status bar. */
    public static final int STATUS_MS = 8000;
    /** Widest a tooltip or quick-info card gets before its text wraps. */
    public static final int CARD_WIDTH = 480;
}
