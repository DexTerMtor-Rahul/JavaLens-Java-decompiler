package com.javalens.fx.features.settings;

import com.javalens.fx.components.Dialog;
import com.javalens.fx.components.Fields;
import com.javalens.fx.components.KeyField;
import com.javalens.fx.components.Texts;
import com.javalens.ui.common.platform.Command;
import com.javalens.ui.common.platform.OwnKeys;
import com.javalens.ui.common.platform.Shortcut;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;

import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Asks for the new key of a command by pressing it, and says who has that key now. */
final class ShortcutDialog {
    private final Dialog dialog;

    /**
     * @param now   its keys so far
     * @param owner the command a key runs now, or null
     * @param done  the new key, and whether the others stay
     */
    ShortcutDialog(String command, List<Shortcut> now, Function<Shortcut, Command> owner, BiConsumer<Shortcut, Boolean> done) {
        KeyField field = new KeyField("New key for " + command);
        Label says = Texts.wrapped(Texts.caption(now.isEmpty() ? "It has no key yet." : "Now: " + texts(now)));
        CheckBox also = Fields.check("Keep " + texts(now) + " as well", false, x -> { });
        VBox body = new VBox(field, says);
        body.getStyleClass().add("jl-shortcut");
        if (!now.isEmpty()) {
            body.getChildren().add(also);
        }
        dialog = new Dialog("Key for " + command, body).cancel("Cancel").primary("Save", () -> done.accept(field.valueProperty().get(), also.isSelected()));
        dialog.startAt(field);
        dialog.setBlocked("Press a key first");
        field.valueProperty().addListener((o, was, s) -> {
            String wrong = OwnKeys.refuse(s);
            Command other = owner.apply(s);
            dialog.setBlocked(wrong);
            says.setText(wrong != null ? wrong + "." : now.contains(s) ? "It has this key already." : other == null ? "This key is free."
                    : other.label().replace("…", "") + " has this key now and loses it.");
        });
    }

    private static String texts(List<Shortcut> keys) {
        return keys.stream().map(Shortcut::text).collect(Collectors.joining(" and "));
    }

    Dialog dialog() {
        return dialog;
    }
}
