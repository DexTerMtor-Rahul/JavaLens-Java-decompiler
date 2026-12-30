package com.javalens.fx;

import com.javalens.fx.components.code.CodeView;
import com.javalens.testkit.SampleArchives;
import com.javalens.ui.common.editor.Place;
import javafx.scene.Node;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Labeled;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.input.KeyCode;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInfo;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/** Engines beside each other, and compiling again what they made. */
class CompareTest {
    @TempDir
    static Path tmp;
    static Path jar;
    Path home;

    @BeforeAll
    static void archives() throws IOException {
        StringBuilder many = new StringBuilder("package app; public class Many { int count;\n");
        for (int i = 0; i < 60; i++) {
            many.append("  void m").append(i).append("(String s) {\n    System.out.println(s);\n    count = s.length();\n").append(i % 25 == 10 ? "    count++;\n" : "").append("  }\n\n");
        }
        many.append("}\n");
        Map<String, byte[]> classes = SampleArchives.compile(Map.of("app/Many.java", many.toString(),
                "app/Same.java", "package app; public class Same { int x;\n  int get() {\n    return x;\n  } }",
                "app/Needs.java", "package app; public class Needs {\n  lib.Gone g;\n  void run() {\n    g.go();\n  } }",
                "lib/Gone.java", "package lib; public class Gone { public void go() { } }"));
        jar = tmp.resolve("app.jar");
        Files.write(jar, SampleArchives.jar(SampleArchives.select(classes, n -> n.startsWith("app/")), false, Map.of()));
    }

    @BeforeEach
    void ownHome(TestInfo t) {
        home = tmp.resolve(t.getTestMethod().orElseThrow().getName());
    }

    private static CodeView from(String engine) {
        return App.visible().stream().filter(n -> n instanceof CodeView && ("Code from " + engine).equals(n.getAccessibleText())).map(CodeView.class::cast)
                .findFirst().orElseThrow(() -> new AssertionError("No column shows " + engine));
    }

    private static boolean ready(String engine) {
        return App.visible().stream().anyMatch(n -> n instanceof CodeView v && ("Code from " + engine).equals(v.getAccessibleText()) && !v.document().text().isEmpty());
    }

    private static void compare(App app, String path) {
        app.code(path);
        app.run("compare");
        Fx.await("both have their code", () -> ready("Vineflower") && ready("CFR"));
        app.layout();
    }

    private static String line(CodeView v) {
        return v.document().lines().line(v.caretLine()).strip();
    }

    @Test
    void differencesAreCountedAndVisitedInBothColumns() {
        Fx.run(() -> {
            try (App app = new App(home).open(jar)) {
                compare(app, "Many.class");
                App.awaitText("2 differences");
                CodeView a = from("Vineflower");
                CodeView b = from("CFR");
                Fx.press(a, KeyCode.DOWN, KeyCode.ALT);
                app.layout();
                assertThat(line(a)).isEqualTo("this.count++;");
                assertThat(line(b)).isEqualTo("++this.count;");
                assertThat(App.says("Difference 1 of 2")).isTrue();
                assertThat(a.topOf(a.caretLine())).as("both are as high as each other").isCloseTo(b.topOf(b.caretLine()), within(0.01));
                int first = a.caretLine();
                Fx.click(App.find("Next difference"));
                assertThat(a.caretLine()).isGreaterThan(first);
                assertThat(line(b)).isEqualTo("++this.count;");
                Fx.press(b, KeyCode.DOWN, KeyCode.ALT);
                assertThat(a.caretLine()).as("after the last one comes the first").isEqualTo(first);
                app.run("back");
                assertThat(app.workbench.editors().current().name()).isEqualTo("Many");
            }
        });
    }

    @Test
    void aSwitchedColumnHasDifferencesOfItsOwn() {
        Fx.run(() -> {
            try (App app = new App(home).open(jar)) {
                compare(app, "Many.class");
                App.awaitText("2 differences");
                MenuButton engine = (MenuButton) App.find("Engine of this column: CFR");
                engine.show();
                List<MenuItem> items = List.copyOf(engine.getItems());
                engine.hide();
                assertThat(items).extracting(MenuItem::getText).contains("Vineflower", "CFR", "Bytecode");
                App.pick(App.item(items, "Bytecode"));
                Fx.await("the bytecode", () -> ready("Bytecode"));
                app.layout();
                Fx.await("the differences of CFR are gone", () -> !App.says("2 differences"));
                CodeView a = from("Vineflower");
                int before = a.caretLine();
                Fx.press(a, KeyCode.DOWN, KeyCode.ALT);
                assertThat(a.caretLine()).isEqualTo(before);
            }
        });
    }

    @Test
    void columnsMoveTogetherUntilThatIsSwitchedOff() {
        Fx.run(() -> {
            try (App app = new App(home).open(jar)) {
                app.services.layout().hideAll(); // room for all switches
                compare(app, "Many.class");
                CodeView a = from("Vineflower");
                CodeView b = from("CFR");
                App.caret(a, "void m30(");
                a.goTo(a.caretLine() + 1, 0, false);
                app.layout();
                assertThat(line(b)).isEqualTo(line(a)).isEqualTo("System.out.println(s);");
                assertThat(b.topOf(b.caretLine())).isCloseTo(a.topOf(a.caretLine()), within(0.01));
                a.scrollSoThat(a.caretLine(), 40);
                app.layout();
                assertThat(b.topOf(b.caretLine())).isCloseTo(a.topOf(a.caretLine()), within(0.01));
                Fx.click(App.find("Scroll together"));
                assertThat(((CheckBox) App.find("Scroll together")).isSelected()).isFalse();
                double there = b.scroll().line();
                a.goTo(0, 0, true);
                app.layout();
                assertThat(b.scroll().line()).isEqualTo((int) there);
            }
        });
    }

    @Test
    void aNarrowTabHasTheSwitchesInAMenu() {
        Fx.run(() -> {
            try (App app = new App(home).open(jar)) {
                compare(app, "Many.class");
                assertThat(App.has("Scroll together")).isFalse();
                assertThat(App.says("2 differences")).isTrue();
                MenuButton more = App.in(app.workbench.editors().current(), MenuButton.class);
                more.show();
                App.pick(App.item(more.getItems(), "Scroll together"));
                more.hide();
                CodeView a = from("Vineflower");
                CodeView b = from("CFR");
                int before = b.caretLine();
                Fx.press(a, KeyCode.END, KeyCode.CONTROL);
                assertThat(b.caretLine()).as("each column on its own now").isEqualTo(before);
            }
        });
    }

    @Test
    void theBytecodeColumnShowsWhatIsOnTheStack() {
        Fx.run(() -> {
            try (App app = new App(home).open(jar)) {
                app.services.layout().hideAll(); // room for all switches
                compare(app, "Same.class");
                App.awaitText("Identical");
                App.awaitText("Recompiles");
                if (App.has("Add column")) {
                    Fx.click(App.find("Add column"));
                }
                Fx.await("the bytecode", () -> ready("Bytecode"));
                app.layout();
                assertThat(App.has("Add column")).as("three are the most").isFalse();
                App.caret(from("Bytecode"), "GETFIELD");
                App.awaitText("Frame at GETFIELD");
                assertThat(App.says("max stack 1")).isTrue();
                assertThat(App.says("Stack: ")).isTrue();
            }
        });
    }

    @Test
    void whatCanNotBeCompiledSaysWhereAndWhy() {
        Fx.run(() -> {
            try (App app = new App(home).open(jar)) {
                CodeView v = app.code("Same.class");
                app.run("recompileCheck");
                App.awaitText("can be compiled again");
                CodeView n = app.code("Needs.class");
                app.run("recompileCheck");
                App.awaitText("Needs has ");
                Node rows = App.visible().stream().filter(x -> "Compile errors".equals(x.getAccessibleText())).findFirst().orElseThrow();
                app.layout();
                Node row = rows.lookupAll(".list-cell").stream().filter(c -> c.lookupAll(".label").stream().anyMatch(l -> ((Labeled) l).getText().contains("lib")))
                        .findFirst().orElseThrow(() -> new AssertionError("no row says what is missing"));
                Fx.click(row);
                app.layout();
                assertThat(app.workbench.root().isAsking()).isFalse();
                assertThat(line(n)).contains("Gone");
                assertThat(v).isNotSameAs(n);
            }
        });
    }

    @Test
    void theTabComesBackAfterARestartAndGoesWithItsArchive() {
        Fx.run(() -> {
            try (App app = new App(home).open(jar)) {
                compare(app, "Many.class");
                assertThat(app.workbench.editors().current().name()).isEqualTo("Compare: Many");
                app.run("find");
                assertThat(app.workbench.editors().current().isFile()).as("Find needs a file and says so").isFalse();
                app.workbench.editors().current().show(new Place.Original(8));
                app.run("exit");
            }
            try (App app = new App(home)) {
                Fx.click(App.find("Reopen last session"));
                app.opened(1);
                Fx.await("both have their code again", () -> ready("Vineflower") && ready("CFR"));
                app.layout();
                assertThat(line(from("Vineflower"))).as("the line of before").isEqualTo("System.out.println(s);");
                app.lens.workspace().close(app.lens.workspace().roots().get(0));
                Fx.await("the tab is gone", () -> app.workbench.editors().current() == null);
            }
        });
    }
}
