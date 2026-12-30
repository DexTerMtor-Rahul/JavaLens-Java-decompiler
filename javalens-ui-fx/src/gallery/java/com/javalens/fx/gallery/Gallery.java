package com.javalens.fx.gallery;

import com.javalens.fx.components.ChoiceBar;
import com.javalens.fx.components.Fields;
import com.javalens.fx.components.Overlay;
import com.javalens.fx.components.RowActions;
import com.javalens.fx.components.RowContent;
import com.javalens.fx.components.Rows;
import com.javalens.fx.components.SplitBox;
import com.javalens.fx.components.Texts;
import com.javalens.fx.dev.Shots;
import com.javalens.fx.theme.AppTheme;
import com.javalens.ui.common.icons.Glyph;
import com.javalens.ui.common.theme.ThemePalette;
import javafx.animation.PauseTransition;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.util.Duration;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;

/** Every component of the design system in every state, in the three themes. */
public final class Gallery extends Application {
    private final BorderPane window = new BorderPane();
    private final Overlay overlay = new Overlay(window);
    private final Map<String, Supplier<Node>> pages = new Pages(overlay).all();
    private final ScrollPane page = new ScrollPane();
    private final ChoiceBar<ThemePalette> themes = ChoiceBar.segments("Theme");
    private ListView<String> list;
    private Stage stage;

    @Override
    public void start(Stage s) {
        stage = s;
        AppTheme.apply(ThemePalette.DEFAULT, false);
        page.setFitToWidth(true);
        page.getStyleClass().add("jl-editor");

        list = Rows.list("Pages", n -> RowContent.of(Glyph.icon("list"), n), new RowActions<String>().onSelect(this::show));
        list.getItems().setAll(pages.keySet());
        ThemePalette.ALL.forEach(p -> themes.add(p, p.name()));
        themes.valueProperty().addListener((o, was, now) -> AppTheme.apply(now, AppTheme.compact()));
        HBox top = new HBox(16, Texts.title("JavaLens design system"), themes,
                Fields.check("Compact", false, on -> AppTheme.apply(AppTheme.palette(), on)));
        top.setAlignment(Pos.CENTER_LEFT);
        top.getStyleClass().add("jl-chrome");
        top.setPadding(new Insets(4, 12, 4, 12));
        window.setTop(top);
        StackPane side = new StackPane(list);
        side.getStyleClass().add("jl-panel");
        window.setCenter(new SplitBox("the list of pages", Orientation.HORIZONTAL, side, page, true, 200, 120));
        list.getSelectionModel().select(0);

        List<String> args = getParameters().getRaw();
        stage.setTitle("JavaLens design system");
        stage.setScene(new Scene(overlay, 1240, args.isEmpty() ? 800 : 1240));
        stage.show();
        if (!args.isEmpty()) {
            shoot(Path.of(args.get(0)));
        }
    }

    private void show(String name) {
        page.setContent(pages.get(name).get());
        page.setVvalue(0);
    }

    // ------------------------------------------------------------------ pictures

    /** Every page in every theme, then the end. The compact density is taken once. */
    private void shoot(Path folder) {
        Deque<Runnable> steps = new ArrayDeque<>();
        String scale = String.valueOf(Math.round(stage.getOutputScaleX() * 100));
        for (ThemePalette p : ThemePalette.ALL) {
            steps.add(() -> themes.setValue(p));
            int n = 1;
            for (String name : pages.keySet()) {
                Path file = folder.resolve(p.id() + "-" + scale + "-" + n++ + "-" + name.toLowerCase(Locale.ROOT).replace(' ', '-') + ".png");
                steps.add(() -> list.getSelectionModel().select(name));
                if (name.startsWith("Menus")) {
                    steps.add(this::openContextMenu);
                }
                steps.add(() -> save(file));
                steps.add(() -> Window.getWindows().stream().filter(w -> w != stage).toList().forEach(Window::hide));
            }
        }
        steps.add(() -> themes.setValue(ThemePalette.DARK));
        steps.add(() -> AppTheme.apply(ThemePalette.DARK, true));
        steps.add(() -> list.getSelectionModel().select("Lists and trees"));
        steps.add(() -> save(folder.resolve("dark-" + scale + "-compact.png")));
        next(steps);
    }

    private void openContextMenu() {
        Node target = stage.getScene().lookup("#context-target");
        var b = target.localToScreen(target.getBoundsInLocal());
        target.fireEvent(new ContextMenuEvent(ContextMenuEvent.CONTEXT_MENU_REQUESTED, 0, 0, b.getMaxX() + 24, b.getMinY(), false, null));
    }

    private void next(Deque<Runnable> steps) {
        PauseTransition wait = new PauseTransition(Duration.millis(120));
        wait.setOnFinished(e -> {
            Runnable r = steps.poll();
            if (r == null) {
                Platform.exit();
                return;
            }
            r.run();
            next(steps);
        });
        wait.play();
    }

    private void save(Path file) {
        try {
            Shots.save(stage, file);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
