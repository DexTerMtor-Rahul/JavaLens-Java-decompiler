package com.javalens.fx.theme;

import com.javalens.fx.components.code.CodeColors;
import com.javalens.ui.common.text.TokenKind;
import com.javalens.ui.common.theme.ColorToken;
import com.javalens.ui.common.theme.DesignTokens;
import com.javalens.ui.common.theme.ThemePalette;
import javafx.application.Application;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontSmoothingType;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.javalens.ui.common.theme.ColorToken.*;

/**
 * The look of the whole application: AtlantaFX's Primer theme, then our palette on its colour
 * variables, then {@code app.css}. They are joined into one user-agent stylesheet, so every
 * window, menu and popup follows a theme switch by itself.
 */
public final class AppTheme {
    /** Text and code fonts; both ship with the application. */
    public static final String FONT_TEXT = "Inter";
    public static final String FONT_CODE = "JetBrains Mono";

    private static final Pattern PLACEHOLDER = Pattern.compile("\\$\\{([a-z0-9-]+)}");
    private static final List<Follower<?>> FOLLOWERS = new ArrayList<>();
    private static ThemePalette palette = ThemePalette.DEFAULT;
    private static boolean compact;
    private static boolean soft = true;
    private static boolean fontsLoaded;

    private AppTheme() {
    }

    /** Another palette or density; letters stay as they are. */
    public static void apply(ThemePalette p, boolean compactRows) {
        apply(p, compactRows, soft);
    }

    /**
     * Switches the whole application. FX thread.
     *
     * @param softText letters smoothed with shades of their own colour. Otherwise with ClearType,
     *                 whose coloured edges make thin stems look hard.
     */
    public static void apply(ThemePalette p, boolean compactRows, boolean softText) {
        loadFonts();
        String css = stylesheet(p, compactRows, softText);
        Application.setUserAgentStylesheet("data:text/css;charset=UTF-8;base64,"
                + Base64.getEncoder().encodeToString(css.getBytes(StandardCharsets.UTF_8)));
        compact = compactRows;
        soft = softText;
        palette = p;
        for (Follower<?> f : List.copyOf(FOLLOWERS)) {
            f.tell();
        }
        FOLLOWERS.removeIf(f -> f.owner.get() == null);
    }

    public static ThemePalette palette() {
        return palette;
    }

    public static boolean compact() {
        return compact;
    }

    public static boolean softText() {
        return soft;
    }

    /** For text that is painted; the stylesheet says the same for all other text. */
    public static FontSmoothingType smoothing() {
        return soft ? FontSmoothingType.GRAY : FontSmoothingType.LCD;
    }

    /**
     * For what is painted or measured rather than styled: {@code change} runs after every switch of
     * the look, as long as the owner is in use. The look outlives every window, so it must not hold
     * on to one: {@code change} gets the owner and doesn't refer to it itself ({@code Logo::draw},
     * not {@code o -> draw()}). FX thread.
     */
    public static <T> void follow(T owner, Consumer<? super T> change) {
        FOLLOWERS.removeIf(f -> f.owner.get() == null);
        FOLLOWERS.add(new Follower<>(new WeakReference<>(owner), change));
    }

    private record Follower<T>(WeakReference<T> owner, Consumer<? super T> change) {
        void tell() {
            T o = owner.get();
            if (o != null) {
                change.accept(o);
            }
        }
    }

    private static void loadFonts() {
        if (fontsLoaded) {
            return;
        }
        fontsLoaded = true;
        for (String f : List.of("inter/Inter-Regular.otf", "inter/Inter-Italic.otf", "inter/Inter-SemiBold.otf",
                "jetbrains_mono/JetBrainsMono-Regular.ttf", "jetbrains_mono/JetBrainsMono-Italic.ttf",
                "jetbrains_mono/JetBrainsMono-Bold.ttf")) {
            try (InputStream in = AppTheme.class.getResourceAsStream("/com/formdev/flatlaf/fonts/" + f)) {
                if (in == null || Font.loadFont(in, DesignTokens.FONT_BODY) == null) {
                    throw new IllegalStateException("Font missing from the application: " + f);
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }

    // ------------------------------------------------------------------ stylesheet

    static String stylesheet(ThemePalette p, boolean compact, boolean softText) {
        String base = resource("/atlantafx/base/theme/primer-" + (p.dark() ? "dark" : "light") + ".css");
        StringBuilder root = new StringBuilder("\n.root {\n");
        variables(p).forEach((k, v) -> root.append("  ").append(k).append(": ").append(v).append(";\n"));
        root.append("}\n");
        Map<String, String> values = sizes(compact);
        values.put("smoothing", softText ? "gray" : "lcd");
        return base + root + fill(resource("/com/javalens/fx/theme/app.css"), values);
    }

    /** AtlantaFX's variables from our palette, then every token of the palette under its own name. */
    static Map<String, String> variables(ThemePalette p) {
        Map<String, String> v = new LinkedHashMap<>();
        map(v, p, "-color-bg-inset", WINDOW_BG);
        map(v, p, "-color-bg-default", PANEL_BG);
        map(v, p, "-color-bg-overlay", ELEVATED);
        map(v, p, "-color-bg-subtle", HOVER);
        map(v, p, "-color-fg-default", TEXT);
        map(v, p, "-color-fg-muted", TEXT_MUTED);
        map(v, p, "-color-fg-subtle", TEXT_FAINT);
        map(v, p, "-color-fg-emphasis", TEXT_ON_ACCENT);
        map(v, p, "-color-border-default", BORDER_STRONG);
        map(v, p, "-color-border-muted", BORDER);
        map(v, p, "-color-border-subtle", BORDER);
        map(v, p, "-color-accent-fg", LINK);
        map(v, p, "-color-accent-emphasis", ACCENT);
        map(v, p, "-color-accent-muted", SELECTION);
        map(v, p, "-color-accent-subtle", INFO_BG);
        map(v, p, "-color-success-fg", SUCCESS_FG);
        map(v, p, "-color-success-subtle", SUCCESS_BG);
        map(v, p, "-color-warning-fg", WARN_FG);
        map(v, p, "-color-warning-subtle", WARN_BG);
        map(v, p, "-color-danger-fg", ERROR_FG);
        map(v, p, "-color-danger-subtle", ERROR_BG);
        map(v, p, "-color-neutral-muted", SELECTION_INACTIVE);
        map(v, p, "-color-neutral-subtle", HOVER);
        // the two greys AtlantaFX uses for hovered and pressed parts
        map(v, p, "-color-base-7", HOVER);
        map(v, p, "-color-base-6", PRESSED);
        v.put("-color-shadow-default", p.dark() ? "rgba(0,0,0,0.6)" : "rgba(31,35,40,0.2)");
        v.put("-jl-scrim", p.dark() ? "rgba(0,0,0,0.55)" : "rgba(31,35,40,0.35)");
        for (ColorToken t : ColorToken.values()) {
            map(v, p, variable(t), t);
        }
        return v;
    }

    private static void map(Map<String, String> v, ThemePalette p, String name, ColorToken t) {
        v.put(name, p.hex(t));
    }

    /** {@code BADGE_CLASS} is {@code -jl-badge-class} in the stylesheet. */
    static String variable(ColorToken t) {
        return "-jl-" + t.name().toLowerCase(Locale.ROOT).replace('_', '-');
    }

    private static Map<String, String> sizes(boolean compact) {
        int row = compact ? DesignTokens.ROW_COMPACT : DesignTokens.ROW;
        Map<String, String> s = new LinkedHashMap<>();
        s.put("font-text", FONT_TEXT);
        s.put("font-code", FONT_CODE);
        put(s, "font-caption", DesignTokens.FONT_CAPTION);
        put(s, "font-body", DesignTokens.FONT_BODY);
        put(s, "font-title", DesignTokens.FONT_TITLE);
        put(s, "font-dialog", DesignTokens.FONT_DIALOG);
        put(s, "font-page", DesignTokens.FONT_PAGE);
        put(s, "s1", DesignTokens.SPACE_1);
        put(s, "s2", DesignTokens.SPACE_2);
        put(s, "s3", DesignTokens.SPACE_3);
        put(s, "s4", DesignTokens.SPACE_4);
        put(s, "s6", DesignTokens.SPACE_6);
        // "in" sits inside a 1 px border, "ring" is the 2 px focus ring around the control
        put(s, "r-row", DesignTokens.RADIUS_ROW);
        put(s, "r-control", DesignTokens.RADIUS_CONTROL);
        put(s, "r-control-in", DesignTokens.RADIUS_CONTROL - 1);
        put(s, "r-control-ring", DesignTokens.RADIUS_CONTROL + 2);
        put(s, "r-popup", DesignTokens.RADIUS_POPUP);
        put(s, "r-popup-in", DesignTokens.RADIUS_POPUP - 1);
        put(s, "r-popup-ring", DesignTokens.RADIUS_POPUP + 2);
        put(s, "row", row);
        put(s, "row-in", row - 2);
        put(s, "row-segment", row - 4);
        put(s, "row-tool", row - 6);
        put(s, "pill", row / 2);
        put(s, "bar", DesignTokens.BAR);
        put(s, "bar-in", DesignTokens.BAR - 1); // above the line at its lower edge
        put(s, "title-box", DesignTokens.ROW_COMPACT);
        put(s, "status-bar", DesignTokens.STATUS_BAR);
        put(s, "card-width", DesignTokens.CARD_WIDTH);
        return s;
    }

    private static void put(Map<String, String> s, String name, int px) {
        s.put(name, String.valueOf(px));
    }

    static String fill(String css, Map<String, String> values) {
        return PLACEHOLDER.matcher(css).replaceAll(r -> {
            String v = values.get(r.group(1));
            if (v == null) {
                throw new IllegalStateException("app.css uses an unknown token: " + r.group());
            }
            return Matcher.quoteReplacement(v);
        });
    }

    static String resource(String path) {
        try (InputStream in = AppTheme.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalStateException("Missing from the application: " + path);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // ------------------------------------------------------------------ painted parts

    /** A colour of the active theme, for painting. Styled nodes use the stylesheet instead. */
    public static Color color(ColorToken t) {
        return color(palette(), t);
    }

    /** A colour of any theme, for a picture of it. */
    public static Color color(ThemePalette p, ColorToken t) {
        int rgb = p.rgb(t);
        return Color.rgb(rgb >> 16 & 0xFF, rgb >> 8 & 0xFF, rgb & 0xFF);
    }

    /** What the code view paints with in a theme. */
    public static CodeColors codeColors(ThemePalette p) {
        Map<TokenKind, Color> t = new EnumMap<>(TokenKind.class);
        for (TokenKind k : TokenKind.values()) {
            t.put(k, color(p, ColorToken.valueOf("SYN_" + k.name())));
        }
        return new CodeColors(color(p, EDITOR_BG), color(p, SYN_DEFAULT), t, color(p, SYN_CURRENT_LINE),
                color(p, SYN_SELECTION), color(p, SYN_LINE_NUMBER), color(p, SYN_LINE_NUMBER_CURRENT), color(p, TEXT_FAINT),
                color(p, SYN_TAB_LINE), color(p, ICON_MUTED), color(p, HOVER), color(p, ICON_ACTIVE), color(p, LINK),
                color(p, TEXT), color(p, SYN_FIND_MATCH), color(p, SYN_FIND_MATCH_BORDER), color(p, SYN_MARK_OCCURRENCE), color(p, DIFF_BG), color(p, BORDER));
    }
}
