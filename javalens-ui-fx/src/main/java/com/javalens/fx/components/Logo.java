package com.javalens.fx.components;

import com.javalens.ui.common.theme.DesignTokens;
import javafx.geometry.Point2D;
import javafx.scene.Scene;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * The JavaLens logo, the same one on light and on dark. JavaFX can't draw SVG, so it exists as
 * pictures in the sizes that 100 to 200% scaling need ({@code :javalens-ui-swing:brandingPictures}
 * draws them). One pixel of a picture is always exactly one of the screen, or its lines get blurred.
 */
public final class Logo extends StackPane {
    private static final int LARGE = 64;
    private static final int[] PICTURES = {16, 20, 24, 25, 28, 30, 32, 35, 36, 40, 42, 48, 56, 60, 64, 72, 80, 84, 96, 112, 128, 192, 256};

    private final ImageView view = new ImageView();
    private final int size;
    private double scale = 1;

    public Logo() {
        this(LARGE);
    }

    /** The icon of the application, as at the left end of a title bar. */
    public static Logo icon() {
        return new Logo(DesignTokens.ICON_CARD);
    }

    private Logo(int size) {
        this.size = size;
        view.setFitWidth(size);
        view.setFitHeight(size);
        view.setSmooth(true);
        getChildren().add(view);
        setMinSize(size, size);
        setMaxSize(size, size);
        // The window is there later than this, and it can move to a screen with another scaling.
        sceneProperty().flatMap(Scene::windowProperty).flatMap(Window::outputScaleXProperty).orElse(1).subscribe(now -> {
            scale = now.doubleValue();
            draw();
        });
        localToSceneTransformProperty().addListener((o, was, now) -> align()); // told of every change only with the values
    }

    /** Where the layout puts this can be between two pixels; the picture then moves to a whole one. */
    private void align() {
        Point2D at = localToScene(0, 0);
        view.setTranslateX(Math.round(at.getX() * scale) / scale - at.getX());
        view.setTranslateY(Math.round(at.getY() * scale) / scale - at.getY());
    }

    private void draw() {
        double wanted = size * scale;
        int px = PICTURES[PICTURES.length - 1];
        for (int i = PICTURES.length - 1; i >= 0 && PICTURES[i] >= wanted - 0.5; i--) {
            px = PICTURES[i];
        }
        view.setImage(picture(px));
        align();
    }

    /** Puts the application's icon on a window, in every size Windows asks for. */
    public static void onWindow(Stage s) {
        List<Image> icons = new ArrayList<>();
        for (int px : PICTURES) {
            icons.add(picture(px));
        }
        s.getIcons().setAll(icons);
    }

    private static Image picture(int px) {
        InputStream in = Logo.class.getResourceAsStream("/com/javalens/ui/branding/png/icon-" + px + ".png");
        if (in == null) {
            throw new IllegalStateException("Picture missing from the application: icon " + px);
        }
        return new Image(in);
    }
}
