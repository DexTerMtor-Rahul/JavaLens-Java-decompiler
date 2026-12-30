package com.javalens.fx.workbench;

import com.javalens.fx.components.Logo;
import com.javalens.fx.theme.AppTheme;
import com.javalens.fx.theme.TitleBar;
import com.javalens.ui.common.platform.Session;
import javafx.application.Platform;
import javafx.geometry.Rectangle2D;
import javafx.stage.Screen;
import javafx.stage.Stage;

/** Title, icon and place of the window. It opens where it was closed, if that screen is still there. */
final class MainWindow {
    private static final double WIDTH = 1280;
    private static final double HEIGHT = 800;
    private static final double LEAST_WIDTH = 720;
    private static final double LEAST_HEIGHT = 480;

    private final Stage stage;
    private final Session session;
    private final Session.Window place;

    MainWindow(Stage stage, Session session) {
        this.stage = stage;
        this.session = session;
        this.place = session.last().window == null ? new Session.Window() : session.last().window;
    }

    void open() {
        Logo.onWindow(stage);
        stage.setMinWidth(LEAST_WIDTH);
        stage.setMinHeight(LEAST_HEIGHT);
        if (!isOnScreen(place)) {
            Rectangle2D s = Screen.getPrimary().getVisualBounds();
            place.width = Math.min(WIDTH, s.getWidth());
            place.height = Math.min(HEIGHT, s.getHeight());
            place.x = s.getMinX() + (s.getWidth() - place.width) / 2;
            place.y = s.getMinY() + (s.getHeight() - place.height) / 2;
        }
        stage.setX(place.x);
        stage.setY(place.y);
        stage.setWidth(place.width);
        stage.setHeight(place.height);
        stage.setMaximized(place.maximized);
        stage.xProperty().addListener(o -> moved());
        stage.yProperty().addListener(o -> moved());
        stage.widthProperty().addListener(o -> moved());
        stage.heightProperty().addListener(o -> moved());
        stage.maximizedProperty().addListener((o, was, now) -> {
            if (!stage.isFullScreen()) {
                place.maximized = now;
            }
        });
        stage.show();
        paintTitle();
        AppTheme.follow(this, MainWindow::paintTitle);
    }

    private void paintTitle() {
        TitleBar.paint(AppTheme.palette());
    }

    /** At least a part that is large enough to grab is on a screen. */
    static boolean isOnScreen(Session.Window w) {
        return w.width >= LEAST_WIDTH && w.height >= LEAST_HEIGHT
                && !Screen.getScreensForRectangle(w.x + w.width / 4, w.y, w.width / 2, 40).isEmpty();
    }

    /** JavaFX reports the size of a maximized or full screen before it says that the window is that. */
    private void moved() {
        Platform.runLater(() -> {
            if (!stage.isMaximized() && !stage.isFullScreen() && !stage.isIconified() && stage.isShowing()) {
                place.x = stage.getX();
                place.y = stage.getY();
                place.width = stage.getWidth();
                place.height = stage.getHeight();
            }
        });
    }

    void remember() {
        session.setWindow(place);
    }

    /** Brings the window to the front, for files that another start of JavaLens sent here. */
    void toFront() {
        stage.setIconified(false);
        stage.toFront();
        stage.requestFocus();
    }
}
