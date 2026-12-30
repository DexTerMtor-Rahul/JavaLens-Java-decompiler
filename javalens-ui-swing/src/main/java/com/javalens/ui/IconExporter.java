package com.javalens.ui;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Draws the artwork as bitmaps, which are kept with the sources ({@code brandingPictures} Gradle task).
 * For the JavaFX UI, which can't draw SVG: the icon in every size. For the packages: a Windows {@code .ico} with a PNG frame for every
 * size in {@code Branding.ICON_SIZES} (16-256 px), and a 1024 px {@code .png}.
 */
public final class IconExporter {
    private IconExporter() {
    }

    public static void main(String[] args) throws IOException {
        if (args.length != 3 || !args[0].equals("--png")) {
            System.err.println("Usage: --png <folder for the pictures of the UI> <folder for the icon of the program>");
            System.exit(2);
        }
        pictures(Path.of(args[1]));
        Path dir = Path.of(args[2]);
        Files.createDirectories(dir);
        int[] sizes = com.javalens.ui.theme.Branding.ICON_SIZES;
        List<byte[]> pngs = new ArrayList<>();
        for (int s : sizes) {
            pngs.add(png(render(s)));
        }
        Files.write(dir.resolve("JavaLens.ico"), ico(sizes, pngs));
        // Full resolution of the SVG master, for installers and stores that want a large bitmap.
        Files.write(dir.resolve("JavaLens.png"), png(render(1024)));
        System.out.println("Icons written to " + dir.toAbsolutePath());
    }

    private static void pictures(Path dir) throws IOException {
        Files.createDirectories(dir);
        for (int s : com.javalens.ui.theme.Branding.ICON_SIZES) {
            Files.write(dir.resolve("icon-" + s + ".png"), png(render(s)));
        }
    }

    /** The app icon rendered from its SVG at exactly {@code size} px. */
    static BufferedImage render(int size) {
        return com.javalens.ui.theme.Branding.image(size);
    }

    private static byte[] png(BufferedImage img) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return out.toByteArray();
    }

    /** ICO container with PNG-compressed frames (supported since Windows Vista). */
    private static byte[] ico(int[] sizes, List<byte[]> pngs) {
        int header = 6 + 16 * sizes.length;
        int total = header + pngs.stream().mapToInt(b -> b.length).sum();
        ByteBuffer bb = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN);
        bb.putShort((short) 0).putShort((short) 1).putShort((short) sizes.length);
        int offset = header;
        for (int i = 0; i < sizes.length; i++) {
            int s = sizes[i];
            bb.put((byte) (s >= 256 ? 0 : s)).put((byte) (s >= 256 ? 0 : s)).put((byte) 0).put((byte) 0);
            bb.putShort((short) 1).putShort((short) 32).putInt(pngs.get(i).length).putInt(offset);
            offset += pngs.get(i).length;
        }
        for (byte[] p : pngs) {
            bb.put(p);
        }
        return bb.array();
    }
}
