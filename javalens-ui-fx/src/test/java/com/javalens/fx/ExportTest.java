package com.javalens.fx;

import com.javalens.fx.components.FileDialogs;
import com.javalens.fx.components.Menus;
import com.javalens.testkit.SampleArchives;
import com.javalens.ui.common.platform.Messages;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ToggleButton;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInfo;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipFile;

import static org.assertj.core.api.Assertions.assertThat;

class ExportTest {
    @TempDir
    static Path shared;
    private static Path ear;
    private Path home;
    private Path out;

    @BeforeAll
    static void archives() throws IOException {
        ear = SampleArchives.writeOrderServiceEar(shared.resolve("order-service.ear"));
    }

    @BeforeEach
    void home(TestInfo t) throws IOException {
        home = shared.resolve(t.getTestMethod().orElseThrow().getName());
        out = Files.createDirectories(home.resolve("out"));
    }

    private static ComboBox<?> what() {
        return App.visible().stream().filter(n -> n instanceof ComboBox<?> && "What to export".equals(n.getAccessibleText())).map(n -> (ComboBox<?>) n)
                .findFirst().orElseThrow();
    }

    private static List<String> offered() {
        return what().getItems().stream().map(i -> i.toString().replaceAll("ExportSource\\[name=([^,]*),.*", "$1")).toList();
    }

    private static void press(App app, String button) {
        app.layout();
        ((Button) App.find(button)).fire();
        app.layout();
    }

    private static Messages.Entry last(App app) {
        List<Messages.Entry> all = app.services.messages().entries();
        return all.get(all.size() - 1);
    }

    @Test
    void theOpenClassIsSaved() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                assertThat(Menus.reason(App.item(app.menus().get(0).getItems(), "Save Source As…"))).isEqualTo("Open a class first");
                app.code("OrderService.class");
                FileDialogs.answerNext(out.resolve("Saved").toFile());
                app.run("saveSource");
                App.awaitText("Saved Saved.java");
                assertThat(Files.readString(out.resolve("Saved.java"))).startsWith("/*\n * Decompiled with JavaLens").contains("class OrderService");
                assertThat(App.has("Show in Explorer")).isTrue();

                Path inTheWay = Files.createDirectory(out.resolve("Folder.java"));
                FileDialogs.answerNext(inTheWay.toFile());
                app.run("saveSource");
                Fx.await("the reason", () -> last(app).level() == Messages.Level.ERROR);
                assertThat(last(app).text()).startsWith("Can't save Folder.java: ");
            }
        });
    }

    @Test
    void theArchiveOfTheOpenClassBecomesAProject() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                app.code("OrderService.class");
                app.run("exportSources");
                assertThat(offered()).containsExactly("order-web.war", "order-service.ear");
                App.awaitText("Decompiles 6 classes and copies 3 other files. The 2 archives in it are copied to libs as they are. To export the sources of one, choose it in the Project panel.");
                Path zip = out.resolve("order-web-sources.zip");
                FileDialogs.answerNext(zip.toFile());
                press(app, "Export…");
                App.awaitText("Exported 6 classes and 5 other files to order-web-sources.zip");
                try (ZipFile z = new ZipFile(zip.toFile())) {
                    assertThat(z.getEntry("build.gradle.kts")).isNotNull();
                    assertThat(z.getEntry("src/main/java/com/acme/order/service/OrderService.java")).isNotNull();
                    assertThat(z.getEntry("libs/order-model-2.4.0.jar")).isNotNull();
                }
            }
        });
    }

    @Test
    void anArchiveWithoutClassesSaysWhereTheSourcesAre() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                app.run("exportSources");
                App.awaitText("It has no classes of its own. Copies 2 other files. The 4 archives in it are copied to libs as they are. To export the sources of one, choose it in the Project panel.");
            }
        });
    }

    @Test
    void aFilledFolderIsAskedAbout() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                Path target = Files.createDirectory(out.resolve("order-web-sources"));
                Files.writeString(target.resolve("mine.txt"), "mine");
                app.code("OrderService.class");
                app.run("exportSources");
                Fx.await("it knows what is in it", () -> App.has("Export…") && !App.says("Looking into"));
                ((ToggleButton) App.find("Folder")).fire();
                FileDialogs.answerNext(out.toFile());
                press(app, "Export…");
                App.awaitText("Write into order-web-sources?");
                app.layout();
                assertThat(target.resolve("src")).doesNotExist();
                press(app, "Replace Files");
                App.awaitText("Exported 6 classes and 5 other files to order-web-sources");
                assertThat(target.resolve("src/main/java/com/acme/order/service/OrderService.java")).exists();
                assertThat(target.resolve("mine.txt")).hasContent("mine");
            }
        });
    }

    @Test
    void aFailureIsShown() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                app.code("OrderService.class");
                app.run("exportSources");
                Fx.await("it knows what is in it", () -> !App.says("Looking into"));
                Path file = Files.writeString(out.resolve("file"), "in the way");
                FileDialogs.answerNext(file.resolve("x.zip").toFile());
                press(app, "Export…");
                Fx.await("the reason", () -> App.says("Can't export order-web.war: "));
                assertThat(last(app).details()).isNotBlank();
            }
        });
    }
}
