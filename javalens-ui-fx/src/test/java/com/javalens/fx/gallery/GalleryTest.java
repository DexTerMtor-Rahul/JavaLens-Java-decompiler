package com.javalens.fx.gallery;

import com.javalens.fx.Fx;
import com.javalens.fx.components.Overlay;
import com.javalens.fx.theme.AppTheme;
import com.javalens.ui.common.theme.ThemePalette;
import javafx.css.CssParser;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Control;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuBar;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TreeView;
import javafx.scene.layout.StackPane;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/** The gallery shows every component, so what holds for each control of the gallery holds for each component. */
class GalleryTest {

    /** Opens every page and hands it over laid out. */
    private static void pages(BiConsumer<String, Node> check) {
        Fx.run(() -> {
            StackPane holder = new StackPane();
            Overlay overlay = new Overlay(holder);
            Fx.show(overlay, 1240, 1240);
            for (Map.Entry<String, Supplier<Node>> p : new Pages(overlay).all().entrySet()) {
                Node page = p.getValue().get();
                holder.getChildren().setAll(new ScrollPane(page));
                Fx.layout(holder);
                check.accept(p.getKey(), page);
            }
        });
    }

    /** Every control a person can see, without the parts a control is made of. */
    private static void controls(Node n, Consumer<Control> c) {
        if (!n.isVisible()) {
            return;
        }
        if (n instanceof Control k && !(n instanceof Label) && !(n instanceof ScrollBar) && !(n instanceof ScrollPane)) {
            c.accept(k);
            return;
        }
        if (n instanceof Parent p) {
            p.getChildrenUnmodifiable().forEach(x -> controls(x, c));
        }
    }

    private static boolean isIn(Node n, String... classes) {
        for (Node p = n; p != null; p = p.getParent()) {
            for (String c : classes) {
                if (p.getStyleClass().contains(c)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static String describe(String page, Node n) {
        return page + ": " + n.getClass().getSimpleName() + " " + n.getStyleClass() + (n instanceof Labeled l ? " \"" + l.getText() + "\"" : "");
    }

    /** A new component belongs in the gallery, because that is where its states and themes are looked at. */
    @Test
    void everyComponentIsShown() throws IOException {
        String gallery = Files.readString(Path.of("src/gallery/java/com/javalens/fx/gallery/Pages.java"));
        Pattern shown = Pattern.compile("^public (?:final |abstract )*class (\\w+)(?:<[^>]*>)? extends", Pattern.MULTILINE);
        // One is the row inside every list; the other has no look of its own, it stacks the panels of a side.
        Set<String> without = Set.of("RowView", "SideStack");
        List<String> missing = new ArrayList<>();
        int seen = 0;
        try (Stream<Path> files = Files.walk(Path.of("src/main/java/com/javalens/fx/components"))) {
            for (Path f : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                Matcher m = shown.matcher(Files.readString(f));
                if (m.find()) {
                    seen++;
                    if (!without.contains(m.group(1)) && !Pattern.compile("\\b" + m.group(1) + "\\b(?!;)").matcher(gallery).find()) {
                        missing.add(m.group(1));
                    }
                }
            }
        }
        assertThat(seen).isGreaterThan(20);
        assertThat(missing).isEmpty();
    }

    @Test
    void everyControlHasANameForScreenReaders() {
        List<String> missing = new ArrayList<>();
        int[] seen = {0};
        pages((name, page) -> controls(page, c -> {
            seen[0]++;
            String text = c.getAccessibleText();
            if (text == null && c instanceof Labeled l) {
                text = l.getText();
            }
            if ((text == null || text.isBlank()) && !(c instanceof MenuBar)) {
                missing.add(describe(name, c));
            }
        }));
        assertThat(seen[0]).isGreaterThan(150);
        assertThat(missing).isEmpty();
    }

    /**
     * Tab reaches every control. The exceptions have a key of their own: the switches in a field
     * (Alt and a letter), the parts of a tab and of a choice bar (arrows, Delete), the list under a
     * chooser's box (arrows), the buttons of the window (Alt+Space, Alt+F4) and the mark that closes a
     * toast, which leaves by itself.
     */
    @Test
    void everyControlIsReachedWithTheKeyboard() {
        List<String> missed = new ArrayList<>();
        pages((name, page) -> controls(page, c -> {
            boolean otherKey = isIn(c, "jl-field-tools", "jl-tab", "jl-segments", "jl-kinds", "jl-pictures", "jl-chooser", "jl-window-buttons", "jl-toast");
            boolean list = c instanceof ListView || c instanceof TreeView;
            boolean canAct = c instanceof ButtonBase || list || c.isFocusTraversable();
            if (canAct && !c.isFocusTraversable() && !otherKey && !(c instanceof MenuBar)) {
                missed.add(describe(name, c));
            }
        }));
        assertThat(missed).isEmpty();
    }

    /** Covers misspelled variables and values, which JavaFX would only write to the log. */
    @Test
    void theStylesFitInEveryTheme() {
        for (ThemePalette p : ThemePalette.ALL) {
            Fx.run(() -> CssParser.errorsProperty().clear());
            pages((name, page) -> {
                AppTheme.apply(p, true);
                Fx.layout(page);
                assertThat(CssParser.errorsProperty()).as(name + " in " + p.name()).isEmpty();
            });
        }
    }
}
