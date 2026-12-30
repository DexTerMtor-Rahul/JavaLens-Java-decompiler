package com.javalens.fx.components;

import com.javalens.fx.Fx;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class ButtonsTest {
    private static final Runnable NOTHING = () -> { };

    private static void use(ButtonBase b) {
        Fx.click(b);
        Fx.press(b, KeyCode.SPACE);
        Fx.press(b, KeyCode.ENTER);
        b.fire(); // what a screen reader does
    }

    @Test
    void anUnavailableButtonDoesNothingButSaysWhy() {
        Fx.run(() -> {
            AtomicInteger ran = new AtomicInteger();
            Button b = Buttons.icon("refresh", "Reload", "F5", ran::incrementAndGet);
            Fx.show(new HBox(b), 200, 100);
            Availability.set(b, "Open an archive first");
            use(b);
            assertThat(ran).hasValue(0);
            assertThat(b.isFocusTraversable()).as("the keyboard still reaches it, to read why").isTrue();
            assertThat(Tips.text(b)).isEqualTo("Reload  F5\nOpen an archive first");
            assertThat(b.getAccessibleHelp()).isEqualTo("Not available: Open an archive first");

            Availability.set(b, "Another reason");
            assertThat(Tips.text(b)).isEqualTo("Reload  F5\nAnother reason");

            Availability.set(b, null);
            assertThat(Availability.isAvailable(b)).isTrue();
            assertThat(Tips.text(b)).isEqualTo("Reload  F5");
            assertThat(b.getAccessibleHelp()).isNull();
            use(b);
            assertThat(ran).hasValue(4);
        });
    }

    @Test
    void anUnavailableToggleKeepsItsState() {
        Fx.run(() -> {
            ToggleButton t = Buttons.toggle("pin", "Always select the open file", null);
            t.setSelected(true);
            Fx.show(new HBox(t), 200, 100);
            Availability.set(t, "Open an archive first");
            use(t);
            assertThat(t.isSelected()).isTrue();
            Availability.set(t, null);
            Fx.click(t);
            assertThat(t.isSelected()).isFalse();
        });
    }

    @Test
    void anUnavailableMenuStaysClosed() {
        Fx.run(() -> {
            MenuButton m = Buttons.dropDown("Vineflower", "engine", "Engine", List.of(Menus.item((String) null, "CFR", null, NOTHING)));
            Fx.show(new HBox(m), 200, 100);
            Availability.set(m, "Open a class first");
            use(m);
            assertThat(m.isShowing()).isFalse();
            Availability.set(m, null);
            Fx.click(m);
            assertThat(m.isShowing()).isTrue();
        });
    }

    @Test
    void anUnavailableMenuItemCanComeBack() {
        Fx.run(() -> {
            AtomicInteger ran = new AtomicInteger();
            MenuItem i = Menus.unavailable(Menus.item("hierarchy", "Type hierarchy", "Ctrl+H", ran::incrementAndGet), "Only for classes");
            i.fire();
            assertThat(ran).hasValue(0);
            assertThat(Menus.reason(i)).isEqualTo("Only for classes");
            Menus.unavailable(i, "Another reason");
            Menus.unavailable(i, null);
            i.fire();
            assertThat(ran).hasValue(1);
            assertThat(Menus.reason(i)).isNull();
        });
    }

    @Test
    void aMenuShowsKeysWithoutReactingToThem() {
        Fx.run(() -> {
            MenuItem i = Menus.item("search", "Quick search", "Shift Shift", NOTHING);
            assertThat(i.getAccelerator().getDisplayText()).isEqualTo("Shift Shift");
            assertThat(i.getAccelerator().match(null)).isFalse();
        });
    }

    @Test
    void choicesMoveWithTheArrowsPastUnavailableOnes() {
        Fx.run(() -> {
            ChoiceBar<String> bar = ChoiceBar.segments("View");
            bar.add("source", "Source").add("bytecode", "Bytecode").add("hex", "Hex");
            Fx.show(new HBox(bar), 400, 100);
            assertThat(bar.getValue()).isEqualTo("source");
            Availability.set(bar.button("bytecode"), "Not for resources");
            Fx.press(bar.button("source"), KeyCode.RIGHT);
            assertThat(bar.getValue()).isEqualTo("hex");
            assertThat(bar.button("hex").isFocusTraversable()).isTrue();
            assertThat(bar.button("source").isFocusTraversable()).as("Tab reaches the bar once").isFalse();
            Fx.press(bar.button("hex"), KeyCode.RIGHT);
            assertThat(bar.getValue()).as("it does not go round").isEqualTo("hex");
            Fx.click(bar.button("bytecode"));
            assertThat(bar.getValue()).isEqualTo("hex");
            assertThat(bar.button("bytecode").isSelected()).isFalse();
            Fx.press(bar.button("hex"), KeyCode.HOME);
            assertThat(bar.getValue()).isEqualTo("source");
            Fx.click(bar.button("source"));
            assertThat(bar.button("source").isSelected()).as("one is always chosen").isTrue();
        });
    }
}
