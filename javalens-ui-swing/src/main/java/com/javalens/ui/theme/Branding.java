package com.javalens.ui.theme;

import com.github.weisj.jsvg.SVGDocument;
import com.github.weisj.jsvg.parser.SVGLoader;
import com.github.weisj.jsvg.view.ViewBox;

import javax.swing.Icon;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The JavaLens icon: a lens with a J in it, its rim made of two braces. It is drawn as SVG in
 * {@code /com/javalens/ui/branding/} and rendered here at the exact pixel size asked for (no
 * bitmap resampling, so it stays sharp at 125%, 150%, 200%…). There is no tile behind it, so the
 * same icon is right on light and on dark. Small sizes have drawings of their own: the same shape
 * with thicker strokes, and the edges of the J on whole pixels.
 */
public final class Branding {
    /** The sizes with a drawing made for exactly them; scaled ones would have lines between two pixels. */
    private static final Set<Integer> FITTED = Set.of(16, 20, 24, 25, 28, 30, 32, 35, 36, 40, 42);

    /** The SVG file for a size. */
    static String drawing(int px) {
        return FITTED.contains(px) ? "icon-" + px : px <= 42 ? "icon-small" : "icon";
    }

    /** Below this size an icon is rendered larger and halved down, which smooths the thin strokes. */
    private static final int SUPERSAMPLE_BELOW = 128;
    private static final Map<String, SVGDocument> DOCUMENTS = new ConcurrentHashMap<>();
    private static final Map<String, BufferedImage> RENDERED = new ConcurrentHashMap<>();

    private Branding() {
    }

    private static SVGDocument document(String drawing) {
        return DOCUMENTS.computeIfAbsent(drawing, d -> {
            URL url = Branding.class.getResource("/com/javalens/ui/branding/" + d + ".svg");
            if (url == null) {
                throw new IllegalStateException("missing branding artwork " + d + ".svg");
            }
            SVGDocument doc = new SVGLoader().load(url);
            if (doc == null) {
                throw new IllegalStateException("unreadable branding artwork " + d + ".svg");
            }
            return doc;
        });
    }

    /**
     * The icon as a {@code px}×{@code px} image (cached): in the window, the title bar, the taskbar,
     * {@code JavaLens.exe} in Explorer and inside the application.
     */
    public static BufferedImage image(int px) {
        return RENDERED.computeIfAbsent(String.valueOf(px), k -> render(drawing(px), px));
    }

    /** The icon in one colour (alpha kept), for example white for High Contrast. */
    static BufferedImage tinted(int px, Color color) {
        return RENDERED.computeIfAbsent(px + "#" + Integer.toHexString(color.getRGB()), k -> {
            BufferedImage src = image(px);
            BufferedImage out = new BufferedImage(px, px, BufferedImage.TYPE_INT_ARGB);
            int rgb = color.getRGB() & 0xFFFFFF;
            for (int y = 0; y < px; y++) {
                for (int x = 0; x < px; x++) {
                    int a = src.getRGB(x, y) >>> 24;
                    out.setRGB(x, y, a << 24 | rgb);
                }
            }
            return out;
        });
    }

    /**
     * Every pixel size Windows asks for, so it always finds an exact frame instead of stretching a
     * neighbour: Explorer list (16 × scale), our title bar (20 × scale), taskbar (24 × scale), Alt+Tab and large
     * icons (32 and 48 × scale) and the logo on the Welcome page (64 × scale) at 100, 125, 150, 175
     * and 200 %, plus Explorer's big views (up to 256, the largest an {@code .ico} frame can be).
     */
    public static final int[] ICON_SIZES = {16, 20, 24, 25, 28, 30, 32, 35, 36, 40, 42, 48, 56, 60, 64, 72, 80, 84, 96, 112, 128, 192, 256};

    /** Window and taskbar icons at every {@link #ICON_SIZES size}. */
    public static List<Image> windowIcons() {
        List<Image> out = new ArrayList<>();
        for (int s : ICON_SIZES) {
            out.add(image(s));
        }
        return out;
    }

    /** The logo for Welcome and About. */
    public static Icon logoIcon(int size) {
        return new CrispIcon(Kind.LOGO, size);
    }

    /** The icon for the toolbar and other small spots; single-colour in High Contrast. */
    public static Icon markIcon(int size) {
        return new CrispIcon(Kind.MARK, size);
    }

    private enum Kind { LOGO, MARK }

    /** Image for {@code kind} in the current theme. */
    private static BufferedImage themed(Kind kind, int px) {
        Palette p = Theme.p();
        return kind == Kind.MARK && p == Palette.HIGH_CONTRAST ? tinted(px, p.text()) : image(px);
    }

    /**
     * Picks the artwork for the current theme at paint time and renders it at the device pixel size
     * of the screen, drawn 1:1 so Swing never resamples it.
     */
    private record CrispIcon(Kind kind, int size) implements Icon {
        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                AffineTransform t = g2.getTransform();
                double sx = t.getScaleX();
                double sy = t.getScaleY();
                BufferedImage img = themed(kind, Math.max(1, (int) Math.round(size * sx)));
                // Device coordinates of the icon's top-left corner, then draw without any scaling.
                double dx = t.getTranslateX() + x * sx;
                double dy = t.getTranslateY() + y * sy;
                g2.setTransform(new AffineTransform(1, 0, 0, 1, Math.round(dx), Math.round(dy)));
                g2.drawImage(img, 0, 0, null);
            } finally {
                g2.dispose();
            }
        }

        @Override
        public int getIconWidth() {
            return size;
        }

        @Override
        public int getIconHeight() {
            return size;
        }
    }

    private static BufferedImage render(String drawing, int px) {
        if (px >= SUPERSAMPLE_BELOW) {
            return draw(drawing, px);
        }
        // Render at 4× and halve twice: steadier anti-aliasing for 1–2 px strokes than drawing at size.
        BufferedImage big = draw(drawing, px * 4);
        return halve(halve(big));
    }

    private static BufferedImage draw(String drawing, int px) {
        BufferedImage out = new BufferedImage(px, px, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            g.setRenderingHint(RenderingHints.KEY_COLOR_RENDERING, RenderingHints.VALUE_COLOR_RENDER_QUALITY);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            document(drawing).render((Component) null, g, new ViewBox(0, 0, px, px));
        } finally {
            g.dispose();
        }
        return out;
    }

    /** Box-filter 2:1 downscale in premultiplied space (no dark fringes around transparent edges). */
    private static BufferedImage halve(BufferedImage src) {
        int w = src.getWidth() / 2;
        int h = src.getHeight() / 2;
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int a = 0;
                int r = 0;
                int gr = 0;
                int b = 0;
                for (int dy = 0; dy < 2; dy++) {
                    for (int dx = 0; dx < 2; dx++) {
                        int p = src.getRGB(2 * x + dx, 2 * y + dy);
                        int pa = p >>> 24;
                        a += pa;
                        r += ((p >> 16) & 0xFF) * pa;
                        gr += ((p >> 8) & 0xFF) * pa;
                        b += (p & 0xFF) * pa;
                    }
                }
                if (a == 0) {
                    continue;
                }
                out.setRGB(x, y, (a / 4) << 24 | (r / a) << 16 | (gr / a) << 8 | (b / a));
            }
        }
        return out;
    }
}
