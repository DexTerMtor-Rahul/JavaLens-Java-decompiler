package com.javalens.fx;

import com.javalens.fx.components.code.CodeView;
import com.javalens.fx.theme.AppTheme;
import com.javalens.testkit.SampleArchives;
import com.javalens.ui.common.platform.Shortcut;
import javafx.scene.Node;
import javafx.scene.text.FontSmoothingType;
import javafx.scene.text.Text;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInfo;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** What changes on the screen at once when a setting changes, whoever changes it. */
class PreferencesTest {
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

    /** All pieces of text on the screen, also those inside of labels and buttons. */
    private static List<Text> texts() {
        List<Text> all = new ArrayList<>();
        for (Node n : App.visible()) {
            if (n instanceof Text t && !t.getText().isBlank()) {
                all.add(t);
            }
        }
        return all;
    }

    @Test
    void textIsSoftUnlessTheUserWantsItSharp() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                app.code("OrderService.class");
                assertThat(app.lens.settings().softText).as("the default").isTrue();
                assertThat(texts()).hasSizeGreaterThan(20).allSatisfy(t -> assertThat(t.getFontSmoothingType()).as(t.getText()).isEqualTo(FontSmoothingType.GRAY));
                assertThat(AppTheme.smoothing()).isEqualTo(FontSmoothingType.GRAY);

                app.services.preferences().change(s -> s.softText = false);
                app.layout();
                assertThat(texts()).allSatisfy(t -> assertThat(t.getFontSmoothingType()).as(t.getText()).isEqualTo(FontSmoothingType.LCD));
                assertThat(AppTheme.smoothing()).as("for text that is painted").isEqualTo(FontSmoothingType.LCD);
            }
        });
    }

    @Test
    void compactRowsAreLowerAndStaySo() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                app.layout();
                double before = rowHeight();
                app.run("compact");
                assertThat(app.lens.settings().compactRows).isTrue();
                assertThat(rowHeight()).isLessThan(before);
            }
            try (App app = new App(home)) {
                assertThat(app.lens.settings().compactRows).isTrue();
            }
        });
    }

    private static double rowHeight() {
        return App.visible().stream().filter(n -> n.getStyleClass().contains("tree-cell")).mapToDouble(n -> n.getLayoutBounds().getHeight()).max().orElseThrow();
    }

    @Test
    void theEditorFollowsItsSettings() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                CodeView v = app.code("OrderService.class");
                double size = v.fontSize();
                app.services.preferences().change(s -> {
                    s.editorFontSize = (int) size + 5;
                    s.showMinimap = false;
                });
                app.layout();
                assertThat(v.fontSize()).isEqualTo(size + 5);
                assertThat(v.options().minimap()).isFalse();
            }
        });
    }

    @Test
    void aKeyOfTheUserWorksAtOnce() {
        Fx.run(() -> {
            try (App app = new App(home)) {
                app.services.preferences().change(s -> s.ownKeys.put("memoryReport", List.of("Ctrl+Alt+M")));
                assertThat(app.workbench.menus().key("memoryReport")).isEqualTo("Ctrl+Alt+M");
                assertThat(app.services.keys().command(Shortcut.parse("Ctrl+Alt+M"))).isEqualTo("memoryReport");
            }
        });
    }
}
