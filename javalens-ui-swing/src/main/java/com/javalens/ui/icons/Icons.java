package com.javalens.ui.icons;

import com.formdev.flatlaf.extras.FlatSVGIcon;
import com.formdev.flatlaf.fonts.inter.FlatInterFont;
import com.javalens.api.vfs.ArchiveFormat;
import com.javalens.api.vfs.Entry;
import com.javalens.index.SymbolKind;
import com.javalens.ui.common.icons.Glyph;
import com.javalens.ui.theme.Palette;
import com.javalens.ui.theme.Theme;

import javax.swing.Icon;
import java.awt.Color;
import java.awt.Component;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * Line icons (Lucide, see {@code icons/LICENSE-lucide.txt}) and painted kind badges (C, I, m, f…).
 * SVGs are drawn in {@code #000000}; a colour filter swaps that for the current theme's tone at
 * paint time, so every icon follows theme switches without being recreated.
 */
public final class Icons {
    private static final Map<String, FlatSVGIcon> CACHE = new ConcurrentHashMap<>();

    /** Standard icon sizes: rows and buttons, tool-window stripes, welcome cards. */
    public static final int SMALL = 16;
    public static final int STRIPE = 18;
    public static final int LARGE = 20;

    /** What an icon is drawn in, resolved against the current palette when painted. */
    public enum Tone {
        NORMAL(Palette::icon),
        ACTIVE(Palette::iconActive),
        MUTED(Palette::iconMuted),
        LINK(Palette::link),
        WARN(Palette::warnFg),
        SUCCESS(Palette::successFg),
        ERROR(Palette::errorFg),
        ON_ACCENT(Palette::textOnAccent);

        private final Function<Palette, Color> colour;

        Tone(Function<Palette, Color> colour) {
            this.colour = colour;
        }

        public Color colour() {
            return colour.apply(Theme.p());
        }
    }

    private Icons() {
    }

    /** A 16 px line icon by name, e.g. {@code folder}, {@code search}. */
    public static FlatSVGIcon get(String name) {
        return get(name, SMALL, Tone.NORMAL);
    }

    public static FlatSVGIcon get(String name, int size) {
        return get(name, size, Tone.NORMAL);
    }

    public static FlatSVGIcon get(String name, Tone tone) {
        return get(name, SMALL, tone);
    }

    public static FlatSVGIcon get(String name, int size, Tone tone) {
        return CACHE.computeIfAbsent(name + "@" + size + "@" + tone, k -> {
            FlatSVGIcon icon = new FlatSVGIcon("com/javalens/ui/icons/" + name + ".svg", size, size);
            icon.setColorFilter(new FlatSVGIcon.ColorFilter(c -> recolour(c, tone)));
            return icon;
        });
    }

    /** The SVGs use pure black for strokes and fills; everything black takes the tone's colour. */
    private static Color recolour(Color c, Tone tone) {
        if ((c.getRGB() & 0xFFFFFF) != 0) {
            return c;
        }
        Color t = tone.colour();
        return c.getAlpha() == 255 ? t : new Color(t.getRed(), t.getGreen(), t.getBlue(), c.getAlpha());
    }

    // ------------------------------------------------------------------ kind badges

    /** Badge for a symbol kind. */
    public static Icon kind(SymbolKind k) {
        return of(Glyph.of(k));
    }

    /** Badge for a symbol kind plus flags (abstract classes, …). */
    public static Icon kind(SymbolKind k, int flags) {
        return of(Glyph.of(k, flags));
    }

    public static Icon badge(String letter, Function<Palette, Color> color) {
        return new Badge(letter, color);
    }

    /** Icon for a tree entry. */
    public static Icon forEntry(Entry e) {
        return of(Glyph.of(e));
    }

    /** Icon for a file by its path or name: descriptors, sources, code, text, images, keys, logs. */
    public static Icon forFileName(String path) {
        return of(Glyph.ofFile(path));
    }

    public static Icon forArchive(ArchiveFormat f) {
        return of(Glyph.of(f));
    }

    private static final Map<Glyph.Badge, Icon> BADGES = new ConcurrentHashMap<>();

    /** The picture for a glyph; null for none. */
    public static Icon of(Glyph g) {
        if (g == null) {
            return null;
        }
        return switch (g) {
            case Glyph.Line l -> get(l.name(), switch (l.tone()) {
                case NORMAL -> Tone.NORMAL;
                case ACTIVE -> Tone.ACTIVE;
                case MUTED -> Tone.MUTED;
                case SUCCESS -> Tone.SUCCESS;
                case WARNING -> Tone.WARN;
                case DANGER -> Tone.ERROR;
                case ON_ACCENT -> Tone.ON_ACCENT;
            });
            case Glyph.Badge b -> BADGES.computeIfAbsent(b, k -> new Badge(k.letter(), p -> p.get(k.color())));
        };
    }

    /** A rounded square with a letter, coloured from the current palette. */
    private record Badge(String letter, Function<Palette, Color> color) implements Icon {
        private static final Font FONT = new Font(FlatInterFont.FAMILY_SEMIBOLD, Font.PLAIN, 10);

        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                g2.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
                g2.setColor(color.apply(Theme.p()));
                g2.fillRoundRect(x + 1, y + 1, 14, 14, 4, 4);
                g2.setColor(Theme.p().onBadge());
                g2.setFont(FONT);
                FontMetrics fm = g2.getFontMetrics();
                float w = (float) fm.getStringBounds(letter, g2).getWidth();
                g2.drawString(letter, x + 1 + (14 - w) / 2f, y + 1 + (14 + fm.getAscent() - fm.getDescent()) / 2f - 0.5f);
            } finally {
                g2.dispose();
            }
        }

        @Override
        public int getIconWidth() {
            return 16;
        }

        @Override
        public int getIconHeight() {
            return 16;
        }
    }
}
