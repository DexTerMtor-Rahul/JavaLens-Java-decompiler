package com.javalens.fx.components;

import com.javalens.ui.common.theme.DesignTokens;
import javafx.animation.FadeTransition;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.layout.Region;
import javafx.stage.Popup;
import javafx.stage.PopupWindow;
import javafx.stage.Window;
import javafx.util.Duration;

/** Small windows over the application. They stay on the screen and close on Esc or a click elsewhere. */
public final class Popups {
    private Popups() {
    }

    /** Shows a popup with its top left corner at a point of the screen. */
    public static Popup at(Region content, Node owner, double screenX, double screenY) {
        if (!content.getStyleClass().contains("jl-popup")) {
            content.getStyleClass().add("jl-popup"); // the same content can be shown again
        }
        Popup p = new Popup();
        p.getContent().add(content);
        p.setAutoHide(true);
        p.setHideOnEscape(true);
        p.setAutoFix(true);
        p.setAnchorLocation(PopupWindow.AnchorLocation.CONTENT_TOP_LEFT); // the shadow around it doesn't count
        content.setOpacity(0);
        p.show(owner, screenX, screenY);
        FadeTransition in = new FadeTransition(Duration.millis(DesignTokens.FADE_MS), content);
        in.setToValue(1);
        in.play();
        return p;
    }

    /** Shows a box to type in, in the upper middle of a window. The keyboard has to be put into it. */
    public static Popup box(Region content, Window owner, double width) {
        content.setPrefWidth(width);
        content.setMaxWidth(width);
        Popup p = new Popup();
        p.getContent().add(content);
        p.setAutoHide(true);
        p.setHideOnEscape(true);
        p.show(owner, owner.getX() + (owner.getWidth() - width) / 2, owner.getY() + owner.getHeight() * 0.13);
        return p;
    }

    /** Shows a popup under a control. */
    public static Popup below(Region content, Node owner) {
        Bounds b = owner.localToScreen(owner.getBoundsInLocal());
        return at(content, owner, b.getMinX(), b.getMaxY() + DesignTokens.SPACE_1);
    }

    /** Shows a popup under a part of a control, for example a word, or over it when there is no room below. */
    public static Popup beside(Region content, Node owner, Bounds onScreen) {
        Popup p = at(content, owner, onScreen.getMinX(), onScreen.getMaxY() + DesignTokens.SPACE_1);
        Bounds window = owner.getScene().getRoot().localToScreen(owner.getScene().getRoot().getBoundsInLocal());
        Runnable place = () -> {
            double height = p.getContent().get(0).getLayoutBounds().getHeight(); // it can be another content by now
            boolean fits = onScreen.getMaxY() + DesignTokens.SPACE_1 + height <= window.getMaxY();
            p.setAnchorY(fits ? onScreen.getMaxY() + DesignTokens.SPACE_1 : onScreen.getMinY() - DesignTokens.SPACE_1 - height);
        };
        p.heightProperty().addListener(o -> place.run());
        place.run();
        return p;
    }

    /** Shows a popup over a control at the bottom of the window, with their right edges in line. */
    public static Popup above(Region content, Node owner) {
        Bounds b = owner.localToScreen(owner.getBoundsInLocal());
        Popup p = at(content, owner, b.getMinX(), b.getMinY());
        Runnable place = () -> {
            p.setAnchorX(b.getMaxX() - content.getWidth());
            p.setAnchorY(b.getMinY() - content.getHeight() - DesignTokens.SPACE_1);
        };
        p.widthProperty().addListener(o -> place.run());
        p.heightProperty().addListener(o -> place.run());
        place.run();
        return p;
    }
}
