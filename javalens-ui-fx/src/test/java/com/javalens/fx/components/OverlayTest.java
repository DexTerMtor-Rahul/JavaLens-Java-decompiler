package com.javalens.fx.components;

import com.javalens.fx.Fx;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.VBox;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class OverlayTest {
    private final List<String> log = new ArrayList<>();
    private final TextField behind = Fields.text("Behind", "");
    private Overlay overlay;

    private void open(Dialog d) {
        overlay = new Overlay(new VBox(behind));
        Fx.show(overlay, 600, 400);
        behind.requestFocus();
        overlay.show(d);
        Fx.layout(overlay);
    }

    private Node focus() {
        return overlay.getScene().getFocusOwner();
    }

    private static String text(Node n) {
        return n instanceof Button b ? b.getText() : n.getAccessibleText();
    }

    @Test
    void escapeCancelsAndTheFocusGoesBack() {
        Fx.run(() -> {
            open(new Dialog("Export", Texts.body("…")).cancel("Cancel").primary("Export", () -> log.add("export")));
            assertThat(text(focus())).isEqualTo("Export");
            Fx.press(focus(), KeyCode.ESCAPE);
            assertThat(log).isEmpty();
            assertThat(overlay.lookup(".jl-dialog")).isNull();
            assertThat(focus()).isSameAs(behind);
        });
    }

    @Test
    void enterConfirmsFromAFieldAndFromTheButton() {
        Fx.run(() -> {
            TextField name = Fields.text("Name", "");
            open(new Dialog("Export", name).cancel("Cancel").primary("Export", () -> log.add("export")));
            name.requestFocus();
            Fx.press(name, KeyCode.ENTER);
            assertThat(log).containsExactly("export");
            assertThat(overlay.lookup(".jl-dialog")).isNull();

            overlay.show(new Dialog("Again", Texts.body("…")).cancel("Cancel").primary("Export", () -> log.add("again")));
            Fx.layout(overlay);
            Fx.press(focus(), KeyCode.ENTER);
            assertThat(log).containsExactly("export", "again");
        });
    }

    @Test
    void aDangerousActionIsNeverTheAnswerToEnter() {
        Fx.run(() -> {
            open(new Dialog("Replace?", Texts.body("…")).cancel("Cancel").danger("Replace", () -> log.add("replace")));
            assertThat(text(focus())).isEqualTo("Cancel");
            Fx.press(focus(), KeyCode.ENTER);
            assertThat(log).isEmpty();
            assertThat(overlay.lookup(".jl-dialog")).as("Enter on Cancel cancels").isNull();
        });
    }

    @Test
    void theFocusStaysInAnOpenDialog() {
        Fx.run(() -> {
            open(new Dialog("Export", Texts.body("…")).cancel("Cancel").primary("Export", () -> { }));
            behind.requestFocus();
            Fx.await("the focus comes back into the dialog", () -> focus() != behind);
            assertThat(text(focus())).isEqualTo("Cancel");
        });
    }

    @Test
    void atMostThreeToastsAndTheirActionRuns() {
        Fx.run(() -> {
            overlay = new Overlay(new VBox());
            Fx.show(overlay, 600, 400);
            for (int i = 1; i <= 4; i++) {
                int n = i;
                overlay.toast(Tone.SUCCESS, "Message " + i, "Undo", () -> log.add("undo " + n));
            }
            List<Node> shown = List.copyOf(overlay.lookupAll(".jl-toast"));
            assertThat(shown).extracting(Node::getAccessibleText).containsExactly("Message 2", "Message 3", "Message 4");
            Fx.layout(overlay);
            ((Button) shown.get(2).lookup(".jl-link")).fire();
            assertThat(log).containsExactly("undo 4");
            Fx.await("the toast leaves", () -> overlay.lookupAll(".jl-toast").size() == 2);
        });
    }
}
