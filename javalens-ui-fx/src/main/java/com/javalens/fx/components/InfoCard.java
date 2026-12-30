package com.javalens.fx.components;

import com.javalens.ui.common.theme.DesignTokens;
import javafx.scene.Node;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import java.util.List;

/** Quick facts about the thing under the pointer: a signature, where it is from, what it does. */
public final class InfoCard extends VBox {
    /**
     * @param code    declaration or value, in the code font
     * @param facts   short lines below it, muted
     * @param actions made with {@link Buttons#link}
     */
    public InfoCard(String code, List<String> facts, List<? extends Node> actions) {
        getStyleClass().add("jl-info-card");
        getChildren().add(Texts.wrapped(Texts.code(code)));
        for (String f : facts) {
            getChildren().add(Texts.wrapped(Texts.caption(f)));
        }
        if (!actions.isEmpty()) {
            HBox row = new HBox(DesignTokens.SPACE_1);
            row.getChildren().addAll(actions);
            // Links have padding of their own; this lines their text up with the text above.
            row.setTranslateX(-DesignTokens.SPACE_1);
            getChildren().add(row);
        }
    }
}
