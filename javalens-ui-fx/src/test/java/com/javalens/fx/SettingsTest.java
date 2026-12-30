package com.javalens.fx;

import atlantafx.base.controls.ToggleSwitch;
import com.javalens.core.Settings;
import com.javalens.fx.components.KeyField;
import com.javalens.fx.components.Menus;
import com.javalens.fx.components.code.CodeView;
import com.javalens.fx.theme.AppTheme;
import com.javalens.testkit.SampleArchives;
import com.javalens.ui.common.platform.Shortcut;
import com.javalens.ui.common.theme.ThemePalette;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ListView;
import javafx.scene.control.Spinner;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.KeyCode;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInfo;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class SettingsTest {
    @TempDir
    static Path tmp;
    static Path ear;
    Path home;

    @BeforeAll
    static void archives() throws IOException {
        ear = SampleArchives.writeOrderServiceEar(tmp.resolve("order-service.ear"));
    }

    @BeforeEach
    void ownHome(TestInfo t) {
        home = tmp.resolve(t.getTestMethod().orElseThrow().getName());
    }

    private static <N extends Node> N named(Class<N> kind, String name) {
        return App.visible().stream().filter(n -> kind.isInstance(n) && name.equals(App.nameOf(n))).map(kind::cast).findFirst()
                .orElseThrow(() -> new AssertionError("No " + kind.getSimpleName() + " is called " + name));
    }

    @SuppressWarnings("unchecked")
    private static ListView<Object> list(String name) {
        return named(ListView.class, name);
    }

    /** Opens the settings in a window that has room for the list of pages. */
    private static void settings(App app) {
        app.services.layout().hideAll();
        app.run("settings");
        app.layout();
    }

    private static void page(App app, int number) {
        list("Pages of the settings").getSelectionModel().select(number);
        app.layout();
    }

    private static void search(App app, String text) {
        named(TextField.class, "Search settings").setText(text);
        app.layout();
    }

    private static Settings saved(Path home) {
        return Settings.load(home.resolve("settings.json"));
    }

    @Test
    void aSettingCountsAtOnceAndIsSaved() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                CodeView v = app.code("OrderService.class");
                double before = v.fontSize();
                settings(app);
                assertThat(app.workbench.editors().current().name()).isEqualTo("Settings");
                assertThat(App.focus()).as("typing searches").isSameAs(named(TextField.class, "Search settings"));

                assertThat(AppTheme.palette()).as("the first start is light").isSameAs(ThemePalette.LIGHT);
                assertThat(named(ToggleButton.class, "Light").isSelected()).isTrue();
                Fx.click(named(ToggleButton.class, "Dark"));
                assertThat(AppTheme.palette()).isSameAs(ThemePalette.DARK);
                assertThat(saved(home).theme).isEqualTo("dark");
                app.run("themeLight");
                assertThat(named(ToggleButton.class, "Light").isSelected()).as("a change in the menu shows here").isTrue();

                named(ToggleSwitch.class, "Compact rows").setSelected(true);
                assertThat(AppTheme.compact()).isTrue();

                page(app, 1);
                Spinner<?> size = named(Spinner.class, "Font size, in px");
                size.increment(3);
                assertThat(v.fontSize()).isEqualTo(before + 3);
                app.run("zoomReset");
                assertThat(size.getValue()).as("the zoom shows here").isEqualTo(13);
                settings(app);
                assertThat(app.workbench.editors().inputs()).as("there is one settings tab").hasSize(2);
            }
        });
    }

    @Test
    void theSearchFindsSettingsOnEveryPageAndShortcuts() {
        Fx.run(() -> {
            try (App app = new App(home)) {
                settings(app);
                page(app, 7);
                search(app, "cache");
                assertThat(list("Pages of the settings").getItems()).extracting(Object::toString).contains("STORAGE").doesNotContain("PLUGINS", "EDITOR");
                assertThat(App.says("Size limit")).isTrue();
                assertThat(App.says("Repository")).isFalse();
                assertThat(App.says("Preset")).as("no title without a row").isFalse();

                search(app, "folding arrows");
                assertThat(App.says("Arrows beside members")).isTrue();
                assertThat(App.says("Minimap")).isFalse();

                search(app, "ctrl+f12");
                assertThat(list("Shortcuts").getItems()).hasSize(1);
                assertThat(App.says("File Structure…")).isTrue();

                search(app, "no such thing");
                assertThat(App.says("No setting and no shortcut has these words.")).isTrue();
                Fx.click(App.find("Show All Settings"));
                app.layout();
                assertThat(list("Pages of the settings").getItems()).hasSize(9);
                assertThat(list("Shortcuts").getItems()).as("the last page looked at, whole again").hasSizeGreaterThan(60);
            }
        });
    }

    /** Appendix B: the Swing page says "Got lass" for gotoClass, and ids for engines and presets. */
    @Test
    void namesAreForPeople() {
        Fx.run(() -> {
            try (App app = new App(home)) {
                app.services.layout().hideAll();
                app.run("keyboardShortcuts");
                app.layout();
                ComboBox<?> preset = named(ComboBox.class, "Keymap");
                assertThat(preset.getButtonCell().getText()).isEqualTo("IntelliJ IDEA");
                assertThat(App.says("Class…")).isTrue();
                assertThat(App.says("gotoClass")).isFalse();
                page(app, 2);
                assertThat(((ComboBox<?>) named(ComboBox.class, "Default engine")).getButtonCell().getText()).isEqualTo("Vineflower");
            }
        });
    }

    private static void change(App app, String search, String command) {
        search(app, search);
        ListView<Object> l = list("Shortcuts");
        int row = l.getItems().stream().map(Object::toString).toList().indexOf(l.getItems().stream().map(Object::toString).filter(s -> s.contains("command=" + command + ",")).findFirst().orElseThrow());
        l.getSelectionModel().select(row);
        Fx.press(l, KeyCode.ENTER);
        app.layout();
    }

    @Test
    void aShortcutIsChangedByPressingIt() {
        Fx.run(() -> {
            try (App app = new App(home)) {
                app.run("keyboardShortcuts");
                app.layout();
                change(app, "bookmark", "bookmark");
                KeyField field = App.visible().stream().filter(KeyField.class::isInstance).map(KeyField.class::cast).findFirst().orElseThrow();
                assertThat(App.focus()).isSameAs(field);
                Fx.click(named(Button.class, "Save"));
                assertThat(app.workbench.root().isAsking()).as("not without a key").isTrue();
                Fx.press(field, KeyCode.K);
                assertThat(App.says("Hold Ctrl or Alt as well")).isTrue();
                Fx.press(field, KeyCode.N, KeyCode.CONTROL);
                assertThat(App.says("Class has this key now and loses it.")).isTrue();
                Fx.press(field, KeyCode.ENTER);
                assertThat(app.workbench.root().isAsking()).isFalse();
                assertThat(app.services.keys().command(Shortcut.parse("Ctrl+N"))).isEqualTo("bookmark");
                assertThat(app.services.keys().text("gotoClass")).isNull();
                assertThat(saved(home).ownKeys.get("bookmark")).isEqualTo(List.of("Ctrl+N"));

                search(app, "bookmark");
                assertThat(App.says("changed")).isTrue();
                Fx.press(list("Shortcuts"), KeyCode.DELETE);
                assertThat(app.services.keys().of("bookmark")).isEmpty();
                Fx.await("Undo", () -> App.has("Undo"));
                app.layout();
                Fx.click(App.find("Undo"));
                assertThat(app.services.keys().text("bookmark")).isEqualTo("Ctrl+N");
                search(app, "");
                Fx.click(named(Button.class, "Reset All"));
                assertThat(app.services.keys().text("bookmark")).isEqualTo("F11");
                assertThat(app.services.keys().text("gotoClass")).isEqualTo("Ctrl+N");
            }
        });
    }

    @Test
    void aSecondKeyCanStandBesideTheFirst() {
        Fx.run(() -> {
            try (App app = new App(home)) {
                app.run("keyboardShortcuts");
                app.layout();
                change(app, "bookmark", "bookmark");
                KeyField field = App.visible().stream().filter(KeyField.class::isInstance).map(KeyField.class::cast).findFirst().orElseThrow();
                Fx.press(field, KeyCode.F9);
                assertThat(App.says("This key is free.")).isTrue();
                App.visible().stream().filter(n -> n instanceof CheckBox c && c.getText().startsWith("Keep F11")).map(CheckBox.class::cast).findFirst().orElseThrow().setSelected(true);
                Fx.click(named(Button.class, "Save"));
                assertThat(app.services.keys().of("bookmark")).extracting(Shortcut::text).containsExactly("F9", "F11");
                change(app, "select all", "selectAll");
                assertThat(app.workbench.root().isAsking()).as("Ctrl+A is fixed").isFalse();
                App.awaitText("can't be changed");
            }
        });
    }

    @Test
    void wrongTextsAreNotTaken() {
        Fx.run(() -> {
            try (App app = new App(home)) {
                settings(app);
                page(app, 5);
                TextField repository = named(TextField.class, "Repository");
                String before = app.lens.settings().mavenRepository;
                repository.requestFocus();
                repository.setText("nexus");
                Fx.press(repository, KeyCode.ENTER);
                assertThat(app.lens.settings().mavenRepository).isEqualTo(before);
                assertThat(repository.getAccessibleHelp()).contains("https://");
                repository.setText("https://nexus.example.com/maven");
                Fx.press(repository, KeyCode.ENTER);
                assertThat(app.lens.settings().mavenRepository).isEqualTo("https://nexus.example.com/maven");
                assertThat(repository.getAccessibleHelp()).isNull();

                TextArea packages = named(TextArea.class, "Packages to look up");
                packages.requestFocus();
                packages.setText("org.apache");
                repository.requestFocus();
                assertThat(app.lens.settings().mavenFilters).contains("+com.google");
                packages.requestFocus();
                packages.setText("+org.apache\n-com");
                repository.requestFocus();
                assertThat(app.lens.settings().mavenFilters).isEqualTo("+org.apache -com");
                Fx.click(named(Button.class, "Default Packages"));
                assertThat(packages.getText()).contains("+com.google");

                page(app, 4);
                TextField types = named(TextField.class, "More archive types");
                types.requestFocus();
                types.setText("*.BAR; .osgi bar");
                Fx.press(types, KeyCode.ENTER);
                assertThat(app.lens.settings().extraArchiveExtensions).containsExactly("bar", "osgi");
                assertThat(types.getText()).isEqualTo("bar, osgi");
                types.setText("");
                Fx.press(types, KeyCode.ENTER);
            }
        });
    }

    @Test
    void openClassesAreDecompiledAgainWithTheNewOptions() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                CodeView v = app.code("OrderService.class");
                settings(app);
                page(app, 2);
                @SuppressWarnings("unchecked")
                ComboBox<String> engine = named(ComboBox.class, "Default engine");
                engine.setValue("cfr");
                assertThat(App.says("CFR")).isTrue();
                ToggleSwitch comments = named(ToggleSwitch.class, "Emit CFR comments");
                comments.setSelected(true);
                assertThat(app.lens.settings().engineOptions.get("cfr")).isEqualTo(Map.of("comments", "true"));
                Fx.click(named(Button.class, "Decompile Again"));
                Fx.await("CFR's comment", () -> v.document().text().contains("Decompiled with CFR"));
                comments.setSelected(false);
                assertThat(app.lens.settings().engineOptions.get("cfr")).as("only what differs is kept").isEmpty();
            }
        });
    }

    @Test
    void theCachesAreMeasuredAndClearedAfterAQuestion() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                app.code("OrderService.class");
                settings(app);
                page(app, 6);
                App.awaitText("indexes ");
                Fx.click(named(Button.class, "Clear Caches…"));
                app.layout();
                assertThat(app.workbench.root().isAsking()).isTrue();
                Fx.press(App.focus(), KeyCode.ENTER);
                assertThat(app.workbench.root().isAsking()).as("Enter is on Cancel").isFalse();
                Fx.click(named(Button.class, "Clear Caches…"));
                app.layout();
                Fx.click(named(Button.class, "Clear Caches"));
                App.awaitText(" freed");
                app.services.preferences().change(s -> s.cacheDir = tmp.resolve("elsewhere").toString());
                assertThat(App.says("after JavaLens is started again")).isTrue();
                app.layout();
                Fx.click(named(Button.class, "Default"));
                assertThat(app.lens.settings().cacheDir).isEmpty();
            }
        });
    }

    @Test
    void theHistoryIsKeptOnlyWhenWanted() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                settings(app);
                page(app, 3);
                named(ToggleSwitch.class, "Remember searches").setSelected(false);
                app.run("findInFiles");
                SearchTest.box().setText("placeOrder");
                Fx.press(SearchTest.box(), KeyCode.ENTER);
                App.awaitText("matches");
                assertThat(app.lens.settings().searchHistory).isEmpty();
                named(ToggleSwitch.class, "Remember searches").setSelected(true);
                SearchTest.box().setText("validate");
                Fx.press(SearchTest.box(), KeyCode.ENTER);
                Fx.await("the search is remembered", () -> !app.lens.settings().searchHistory.isEmpty());
                Fx.click(named(Button.class, "Clear"));
                assertThat(app.lens.settings().searchHistory).isEmpty();
            }
        });
    }

    @Test
    void theTabComesBackWithItsPage() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                settings(app);
                page(app, 6);
                app.run("exit");
            }
            try (App app = new App(home)) {
                app.run("openLast");
                app.opened(1);
                Fx.await("the settings are back", () -> app.workbench.editors().current() != null);
                app.layout();
                assertThat(App.says("Size limit")).isTrue();
                assertThat(app.services.commands().unavailable(app.services.commands().get("closeTab"))).isNull();
            }
        });
    }
}
