package com.javalens.fx.components;

import com.javalens.ui.common.icons.Glyph;
import com.javalens.ui.common.theme.DesignTokens;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.io.File;
import java.util.List;
import java.util.function.Consumer;

/** Large targets for a page that is otherwise empty. */
public final class Cards {
    private static final PseudoClass DROP_READY = PseudoClass.getPseudoClass("drop-ready");

    private Cards() {
    }

    /** A card that is one big button. */
    public static Button action(String icon, String title, String help, String shortcut, Runnable action) {
        StackPane tile = new StackPane(new Icon(icon, DesignTokens.ICON_CARD, Glyph.Tone.ACTIVE));
        tile.getStyleClass().add("jl-card-tile");
        VBox text = new VBox(2, Texts.title(title), Texts.caption(help));
        text.setAlignment(Pos.CENTER_LEFT);
        text.setMinWidth(0);
        HBox.setHgrow(text, Priority.ALWAYS);
        HBox body = new HBox(tile, text);
        body.getStyleClass().add("jl-card-body");
        if (shortcut != null) {
            body.getChildren().add(Chips.keys(shortcut));
        }
        Button b = new Button();
        b.getStyleClass().add("jl-card");
        b.setGraphic(body);
        b.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        b.setMaxWidth(Double.MAX_VALUE);
        b.setMinWidth(260);
        b.setAccessibleText(title + ". " + help);
        b.setOnAction(e -> action.run());
        body.prefWidthProperty().bind(b.widthProperty().subtract(2 * DesignTokens.SPACE_4 + 2));
        return b;
    }

    /** Files can be dropped here, and on the whole window. {@code others} are other ways to do the same. */
    public static Region dropZone(String text, Consumer<List<File>> open, Node... others) {
        HBox box = new HBox(new Icon("drop", DesignTokens.ICON_CARD, Glyph.Tone.MUTED), Texts.muted(text));
        box.getChildren().addAll(others);
        box.getStyleClass().add("jl-drop-zone");
        box.setOnDragOver(e -> {
            if (e.getDragboard().hasFiles()) {
                e.acceptTransferModes(TransferMode.COPY);
                box.pseudoClassStateChanged(DROP_READY, true);
            }
            e.consume();
        });
        box.setOnDragExited(e -> box.pseudoClassStateChanged(DROP_READY, false));
        box.setOnDragDropped(e -> {
            open.accept(e.getDragboard().getFiles());
            e.setDropCompleted(true);
            e.consume();
        });
        return box;
    }
}
