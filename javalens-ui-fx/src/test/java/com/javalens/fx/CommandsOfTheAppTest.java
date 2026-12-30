package com.javalens.fx;

import com.javalens.fx.components.Menus;
import com.javalens.ui.common.icons.IconPaths;
import com.javalens.ui.common.platform.Command;
import com.javalens.ui.common.platform.Keybindings;
import com.javalens.ui.common.platform.Shortcut;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/** What the application offers: nothing of the Swing UI is lost, and nothing is offered twice or without a word. */
class CommandsOfTheAppTest {
    private static final Path SWING = Path.of("../javalens-ui-swing/src/main/java/com/javalens/ui/MainFrame.java");

    @TempDir
    Path home;

    @Test
    void everySwingActionHasAPlace() throws Exception {
        Set<String> swing = new TreeSet<>();
        Matcher m = Pattern.compile("\\baction\\(\"([^\"]+)\"").matcher(Files.readString(SWING));
        while (m.find()) {
            swing.add(m.group(1));
        }
        assertThat(swing).hasSizeGreaterThan(50);
        Fx.run(() -> {
            try (App app = new App(home)) {
                assertThat(swing).allMatch(app.services.commands()::has);
            }
        });
    }

    @Test
    void everyCommandCanBeFoundAndSaysWhyItCannotRun() {
        Fx.run(() -> {
            try (App app = new App(home)) {
                Set<String> inSubMenus = new HashSet<>();
                List<Command> all = app.services.commands().all();
                all.stream().filter(Command::isMenu).flatMap(c -> c.children().stream()).forEach(c -> inSubMenus.add(c.id()));
                Set<String> labels = new HashSet<>();
                for (Command c : all) {
                    assertThat(c.label()).as(c.id()).isNotBlank();
                    assertThat(labels.add(c.label())).as("two commands are called " + c.label()).isTrue();
                    assertThat(c.menu() != null || inSubMenus.contains(c.id())).as(c.id() + " is in a menu").isTrue();
                    String reason = app.services.commands().unavailable(c);
                    assertThat(reason == null || !reason.isBlank()).as(c.id()).isTrue();
                    if (c.icon() != null) {
                        assertThat(IconPaths.of(c.icon())).as(c.id()).isNotEmpty();
                    }
                }
            }
        });
    }

    @Test
    void theMenuBarShowsEveryCommandOnceWithItsKey() {
        Fx.run(() -> {
            try (App app = new App(home)) {
                Set<String> shown = new HashSet<>();
                for (Menu m : app.menus()) {
                    assertThat(m.getText()).as("a letter for Alt").contains("_");
                    assertThat(m.getItems()).as(m.getText()).isNotEmpty();
                    assertThat(m.getItems().get(m.getItems().size() - 1)).as("ends with a line: " + m.getText()).isNotInstanceOf(SeparatorMenuItem.class);
                    for (MenuItem i : m.getItems()) {
                        if (i instanceof SeparatorMenuItem) {
                            continue;
                        }
                        assertThat(shown.add(i.getText())).as(i.getText()).isTrue();
                        assertThat(i instanceof Menu || Menus.reason(i) != null || i.getOnAction() != null).as(i.getText() + " does something or says why not").isTrue();
                    }
                }
                for (Command c : app.services.commands().all()) {
                    if (c.menu() != null) {
                        assertThat(shown).contains(c.label());
                    }
                }
                MenuItem open = App.item(app.menus().get(0).getItems(), "Open File…");
                assertThat(open.getAccelerator().getDisplayText()).isEqualTo("Ctrl+O");
                assertThat(Menus.reason(App.item(app.menus().get(0).getItems(), "Close Tab"))).isEqualTo("No tab is open");
            }
        });
    }

    @Test
    void everyKeyRunsTheCommandItIsShownFor() {
        Fx.run(() -> {
            try (App app = new App(home)) {
                Keybindings keys = app.services.keys();
                for (Keybindings.Preset p : Keybindings.Preset.values()) {
                    keys.use(p, Map.of());
                    for (Command c : app.services.commands().all()) {
                        String text = keys.text(c.id());
                        if (text != null && !c.id().equals(Keybindings.QUICK_SEARCH)) {
                            assertThat(keys.command(Shortcut.parse(text))).as(p + " " + text).isEqualTo(c.id());
                        }
                    }
                }
            }
        });
    }
}
