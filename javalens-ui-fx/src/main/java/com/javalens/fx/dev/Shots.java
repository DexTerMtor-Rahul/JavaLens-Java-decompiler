package com.javalens.fx.dev;

import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.SnapshotParameters;
import javafx.scene.image.PixelReader;
import javafx.scene.image.WritableImage;
import javafx.scene.paint.Color;
import javafx.scene.transform.Transform;
import javafx.stage.PopupWindow;
import javafx.stage.Stage;
import javafx.stage.Window;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Pictures of our own windows for checking the design and for the demo script. The scene is drawn
 * again into an image; nothing is ever read from the screen.
 */
public final class Shots {
    private Shots() {
    }

    /** Saves a window with its open menus and popups as PNG, in the resolution it has on screen. */
    public static void save(Stage stage, Path file) throws IOException {
        double scale = stage.getOutputScaleX();
        Scene scene = stage.getScene();
        BufferedImage all = draw(scene.getRoot(), scale, true, new Rectangle2D(0, 0, scene.getWidth() * scale, scene.getHeight() * scale));
        for (Window w : Window.getWindows()) {
            if (w instanceof PopupWindow p && p.isShowing()) {
                double x = p.getX() - stage.getX() - scene.getX();
                double y = p.getY() - stage.getY() - scene.getY();
                BufferedImage popup = draw(p.getScene().getRoot(), scale, false, null);
                all.createGraphics().drawImage(popup, (int) Math.round(x * scale), (int) Math.round(y * scale), null);
            }
        }
        Files.createDirectories(file.toAbsolutePath().getParent());
        ImageIO.write(all, "png", file.toFile());
    }

    private static BufferedImage draw(Node n, double scale, boolean opaque, Rectangle2D part) {
        SnapshotParameters p = new SnapshotParameters();
        p.setTransform(Transform.scale(scale, scale));
        p.setViewport(part);
        p.setFill(opaque ? Color.BLACK : Color.TRANSPARENT);
        WritableImage img = n.snapshot(p, null);
        int w = (int) img.getWidth();
        int h = (int) img.getHeight();
        BufferedImage out = new BufferedImage(w, h, opaque ? BufferedImage.TYPE_INT_RGB : BufferedImage.TYPE_INT_ARGB);
        PixelReader r = img.getPixelReader();
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                out.setRGB(x, y, r.getArgb(x, y));
            }
        }
        return out;
    }
}
