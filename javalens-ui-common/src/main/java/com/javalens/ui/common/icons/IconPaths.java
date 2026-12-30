package com.javalens.ui.common.icons;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The line icons (Lucide, see {@code icons/LICENSE-lucide.txt}) as one path each, for toolkits
 * that draw paths but don't read SVG files. Every icon is drawn on a 24 × 24 grid with strokes
 * of {@link #STROKE}, round caps and joins, and no fill.
 */
public final class IconPaths {
    public static final double GRID = 24;
    public static final double STROKE = 1.75;

    private static final Map<String, String> CACHE = new ConcurrentHashMap<>();
    private static final Pattern SHAPE = Pattern.compile("<(path|circle|rect|line|polyline)\\s([^>]*?)/?>");
    private static final Pattern ATTRIBUTE = Pattern.compile("([a-z0-9]+)=\"([^\"]*)\"");

    private IconPaths() {
    }

    /** Path data of an icon, for example {@code search}. */
    public static String of(String name) {
        return CACHE.computeIfAbsent(name, IconPaths::load);
    }

    private static String load(String name) {
        try (InputStream in = IconPaths.class.getResourceAsStream("/com/javalens/ui/icons/" + name + ".svg")) {
            if (in == null) {
                throw new IllegalArgumentException("No icon named " + name);
            }
            return toPath(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static String toPath(String svg) {
        StringBuilder out = new StringBuilder();
        Matcher m = SHAPE.matcher(svg);
        while (m.find()) {
            Map<String, String> a = new java.util.HashMap<>();
            Matcher am = ATTRIBUTE.matcher(m.group(2));
            while (am.find()) {
                a.put(am.group(1), am.group(2));
            }
            if (!out.isEmpty()) {
                out.append(' ');
            }
            switch (m.group(1)) {
                // A path may start with a relative "m"; after another shape that would continue from its end.
                case "path" -> out.append("M0 0").append(a.get("d"));
                case "circle" -> {
                    double r = num(a, "r");
                    out.append("M%s %sa%s %s 0 1 0 %s 0a%s %s 0 1 0 %s 0z".formatted(n(num(a, "cx") - r), n(num(a, "cy")),
                            n(r), n(r), n(2 * r), n(r), n(r), n(-2 * r)));
                }
                case "rect" -> {
                    double w = num(a, "width");
                    double h = num(a, "height");
                    double r = Math.min(num(a, "rx"), Math.min(w, h) / 2);
                    String corner = "a" + n(r) + " " + n(r) + " 0 0 1 ";
                    out.append('M').append(n(num(a, "x") + r)).append(' ').append(n(num(a, "y")))
                            .append('h').append(n(w - 2 * r)).append(corner).append(n(r)).append(' ').append(n(r))
                            .append('v').append(n(h - 2 * r)).append(corner).append(n(-r)).append(' ').append(n(r))
                            .append('h').append(n(2 * r - w)).append(corner).append(n(-r)).append(' ').append(n(-r))
                            .append('v').append(n(2 * r - h)).append(corner).append(n(r)).append(' ').append(n(-r)).append('z');
                }
                case "line" -> out.append("M%s %sL%s %s".formatted(a.get("x1"), a.get("y1"), a.get("x2"), a.get("y2")));
                default -> out.append("M").append(a.get("points").strip());
            }
        }
        return out.toString();
    }

    private static double num(Map<String, String> a, String key) {
        String v = a.get(key);
        return v == null ? 0 : Double.parseDouble(v);
    }

    private static String n(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(v);
    }
}
