package com.javalens.fx.components;

import com.javalens.fx.theme.AppTheme;
import com.javalens.ui.common.theme.ColorToken;
import javafx.geometry.Pos;
import javafx.scene.control.ScrollPane;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.image.WritableImage;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.Background;
import javafx.scene.layout.BackgroundFill;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.ImagePattern;

/**
 * A picture. It opens in its own size, or smaller when it wouldn't fit, and can be enlarged. Squares
 * behind it show where it is transparent, so a dark logo is still seen in the dark theme.
 */
public final class PictureView extends StackPane {
    private static final int[] STEPS = {5, 10, 25, 50, 75, 100, 150, 200, 300, 400, 800, 1600};
    private static final int SQUARE = 8;

    private final Image image;
    private final ImageView view;
    private final StackPane sheet;
    private final ScrollPane scroll;
    /** In percent; 0 as long as it follows the size of the window. */
    private int chosen;
    private Runnable onZoom = () -> { };

    public PictureView(String name, Image image) {
        this.image = image;
        view = new ImageView(image);
        view.setPreserveRatio(true);
        sheet = new StackPane(view);
        sheet.setMaxSize(USE_PREF_SIZE, USE_PREF_SIZE);
        StackPane middle = new StackPane(sheet);
        middle.setAlignment(Pos.CENTER);
        middle.getStyleClass().add("jl-picture");
        scroll = new ScrollPane(middle);
        scroll.setFitToWidth(true);
        scroll.setFitToHeight(true);
        scroll.setPannable(true);
        scroll.setFocusTraversable(true);
        scroll.setAccessibleText(name);
        scroll.addEventFilter(ScrollEvent.SCROLL, e -> {
            if (e.isControlDown()) {
                zoom(e.getDeltaY() > 0 ? 1 : -1);
                e.consume();
            }
        });
        getChildren().add(scroll);
        setMinSize(0, 0);
        widthProperty().addListener(o -> size());
        heightProperty().addListener(o -> size());
        repaint();
        size();
    }

    /** Called when {@link #percent} has changed. */
    public void setOnZoom(Runnable r) {
        onZoom = r;
    }

    /** One step larger or smaller; 0 goes back to the size it opened in. */
    public void zoom(int step) {
        int now = percent();
        if (step == 0) {
            chosen = 0;
        } else if (step > 0) {
            for (int s : STEPS) {
                if (s > now) {
                    chosen = s;
                    break;
                }
            }
        } else {
            for (int i = STEPS.length - 1; i >= 0; i--) {
                if (STEPS[i] < now) {
                    chosen = STEPS[i];
                    break;
                }
            }
        }
        size();
        onZoom.run();
    }

    public int percent() {
        if (chosen > 0) {
            return chosen;
        }
        double room = Math.min((getWidth() - 48) / image.getWidth(), (getHeight() - 48) / image.getHeight());
        return room <= 0 ? 100 : (int) Math.max(1, Math.min(100, Math.floor(room * 100)));
    }

    private void size() {
        int p = percent();
        view.setFitWidth(Math.max(1, image.getWidth() * p / 100));
        view.setSmooth(p <= 100); // enlarged, every pixel should be seen as it is
        onZoom.run();
    }

    /** Colours of the squares, after the theme changed. */
    public void repaint() {
        WritableImage two = new WritableImage(2 * SQUARE, 2 * SQUARE);
        for (int y = 0; y < 2 * SQUARE; y++) {
            for (int x = 0; x < 2 * SQUARE; x++) {
                two.getPixelWriter().setColor(x, y, AppTheme.color(x / SQUARE == y / SQUARE ? ColorToken.PANEL_BG : ColorToken.PRESSED));
            }
        }
        sheet.setBackground(new Background(new BackgroundFill(new ImagePattern(two, 0, 0, 2 * SQUARE, 2 * SQUARE, false), null, null)));
    }

    @Override
    public void requestFocus() {
        scroll.requestFocus();
    }
}
