package com.javalens.fx.features.archives;

import com.javalens.fx.components.Buttons;
import com.javalens.fx.components.Cards;
import com.javalens.fx.components.Chips;
import com.javalens.fx.components.Explorer;
import com.javalens.fx.components.Logo;
import com.javalens.fx.components.Menus;
import com.javalens.fx.components.RowActions;
import com.javalens.fx.components.RowContent;
import com.javalens.fx.components.Rows;
import com.javalens.fx.components.StateView;
import com.javalens.fx.components.Texts;
import com.javalens.fx.theme.AppTheme;
import com.javalens.fx.workbench.Workbench;
import com.javalens.ui.common.icons.Glyph;
import com.javalens.ui.common.platform.Commands;
import com.javalens.ui.common.platform.Keybindings;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * The middle of the window while no file is open. Without an archive it is the Welcome page: open
 * something, or go on with what was open before. With one it says how to get to a class.
 */
final class StartPage extends StackPane {
    private static final int RECENT = 8;

    private final Workbench workbench;
    private final Archives archives;
    private final List<Path> last;
    private final ListView<Path> recent;
    private final VBox recentPart;
    private final Button first;
    private final ScrollPane welcome;
    private final Node openClass;

    StartPage(Workbench w, Archives archives, List<Path> last) {
        this.workbench = w;
        this.archives = archives;
        this.last = last;
        Commands commands = w.services().commands();

        VBox titles = new VBox(Texts.page("JavaLens"), Texts.muted("Decompile, search and navigate Java archives, class files and folders"));
        titles.setAlignment(Pos.CENTER_LEFT);
        HBox head = new HBox(new Logo(), titles);
        head.getStyleClass().add("jl-welcome-head");

        first = Cards.action("open", "Open file…", "JAR, WAR, EAR, class, log", w.menus().key("open"), () -> commands.run("open"));
        Button jdk = Cards.action("globe", "Browse JDK runtime", "The classes of Java itself", null, () -> commands.run("openJdk"));
        HBox cards = new HBox(first, jdk);
        cards.getStyleClass().add("jl-welcome-cards");
        HBox.setHgrow(first, Priority.ALWAYS);
        HBox.setHgrow(jdk, Priority.ALWAYS);

        recent = Rows.list("Recent archives", StartPage::row, new RowActions<Path>().openOnClick()
                .onOpen(p -> {
                    archives.open(List.of(p));
                    return true;
                })
                .menu(p -> menu(p.get(0))).copy(Path::toString).onDelete(p -> p.forEach(archives::forget)));
        HBox recentHead = new HBox(Texts.section("Recent"));
        recentHead.getStyleClass().add("jl-welcome-section");
        if (!last.isEmpty()) {
            HBox space = new HBox();
            HBox.setHgrow(space, Priority.ALWAYS);
            recentHead.getChildren().addAll(space, Buttons.link(last.size() == 1 ? "Reopen last session" : "Reopen last session (" + last.size() + " archives)",
                    () -> commands.run("openLast")));
        }
        recentPart = new VBox(recentHead, recent);

        HBox hint = new HBox(Texts.muted("Search, or find a command:"), Chips.keys(w.menus().key(Keybindings.QUICK_SEARCH)));
        hint.getStyleClass().add("jl-welcome-hint");

        VBox page = new VBox(head, cards, Cards.dropZone("Drop archives, classes or folders here, or", files -> w.openFiles(files.stream().map(File::toPath).toList()),
                Buttons.link("open a folder", () -> commands.run("openFolder"))), recentPart, hint);
        page.setMaxHeight(USE_PREF_SIZE); // so it sits in the middle
        page.getStyleClass().add("jl-welcome");
        StackPane middle = new StackPane(page);
        middle.getStyleClass().add("jl-welcome-page");
        welcome = new ScrollPane(middle);
        welcome.setFitToWidth(true);
        welcome.setFitToHeight(true);
        openClass = StateView.empty("project", "Open a class from the Project panel with a double-click or Enter.", "Go to Project", () -> w.showView("tw.project"));

        archives.onChange(this::show);
        AppTheme.follow(this, StartPage::show);
        show();
    }

    private void show() {
        recent.getItems().setAll(archives.recent(RECENT));
        Rows.fit(recent);
        boolean any = !recent.getItems().isEmpty();
        recentPart.setVisible(any);
        recentPart.setManaged(any);
        Node page = archives.roots().isEmpty() ? welcome : openClass;
        if (!getChildren().equals(List.of(page))) {
            getChildren().setAll(page);
        }
    }

    @Override
    public void requestFocus() {
        (archives.roots().isEmpty() ? first : openClass.lookup(".button")).requestFocus();
    }

    private static RowContent row(Path p) {
        String folder = p.getParent() == null ? null : p.getParent().toString();
        return RowContent.of(Glyph.icon(Files.isDirectory(p) ? "folder" : "jar"), String.valueOf(p.getFileName() == null ? p : p.getFileName()))
                .detail(folder).tip(p.toString());
    }

    private List<MenuItem> menu(Path p) {
        return List.of(Menus.item("open", "Open", null, () -> archives.open(List.of(p))),
                Menus.line(),
                Menus.item("copy", "Copy Path", null, () -> Rows.copy(p.toString())),
                Menus.item("external", "Show in Explorer", null, () -> Explorer.show(p)),
                Menus.line(),
                Menus.item("trash", "Remove from Recent", null, () -> archives.forget(p)));
    }
}
