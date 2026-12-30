package com.javalens.fx.features.settings;

import com.javalens.fx.components.Buttons;
import com.javalens.fx.components.Form;
import com.javalens.fx.components.Menus;
import com.javalens.fx.components.RowActions;
import com.javalens.fx.components.RowContent;
import com.javalens.fx.components.Rows;
import com.javalens.fx.components.SearchField;
import com.javalens.fx.components.StateView;
import com.javalens.fx.components.Texts;
import com.javalens.fx.workbench.Editor;
import com.javalens.fx.workbench.Workbench;
import com.javalens.ui.common.editor.Place;
import com.javalens.ui.common.icons.Glyph;
import javafx.scene.Node;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** The pages at the left, one of them at the right. A search shows what fits from all pages, one below the other. */
final class SettingsEditor implements Editor {
    /** Narrower than this, the list of pages becomes a menu. */
    private static final double NARROW = 620;

    private record Made(VBox node, Form form) {
    }

    private final Object input;
    private final Pages pages;
    private final Map<Page, Made> made = new EnumMap<>(Page.class);
    /** While something is searched for: how many settings of each page fit. */
    private final Map<Page, Integer> hits = new EnumMap<>(Page.class);
    private final SearchField search = new SearchField("Search settings", "Search settings and shortcuts");
    private final ListView<Page> list;
    private final MenuButton chooser = Buttons.dropDown(Page.APPEARANCE.title, "menu", "Page", this::choices);
    private final VBox content = new VBox();
    private final ScrollPane scroll = new ScrollPane(content);
    private final StateView state = new StateView(scroll);
    private final BorderPane node = new BorderPane();
    private Page page = Page.APPEARANCE;
    private boolean filling;

    SettingsEditor(Workbench w, Object input) {
        this.input = input;
        pages = new Pages(w);
        list = Rows.list("Pages of the settings", p -> {
            RowContent c = RowContent.of(Glyph.icon(p.icon), p.title);
            return hits.containsKey(p) ? c.count(hits.get(p)) : c;
        }, new RowActions<Page>().onSelect(p -> {
            if (!filling) {
                show(p);
            }
        }).onEscape(this::focus));
        content.getStyleClass().add("jl-settings");
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        chooser.setMinWidth(Region.USE_PREF_SIZE);
        HBox bar = new HBox(chooser, search);
        bar.getStyleClass().add("jl-settings-bar");
        list.getStyleClass().add("jl-settings-pages");
        node.setMinSize(0, 0);
        node.setTop(bar);
        node.setCenter(state);
        node.widthProperty().addListener((o, was, now) -> narrow(now.doubleValue() < NARROW));
        narrow(false);
        search.textProperty().addListener(o -> filter());
        search.addEventHandler(KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == KeyCode.DOWN && list.getParent() != null) {
                list.requestFocus();
                e.consume();
            }
        });
        filter();
    }

    private void narrow(boolean on) {
        chooser.setVisible(on);
        chooser.setManaged(on);
        node.setLeft(on ? null : list);
    }

    private List<MenuItem> choices() {
        return Arrays.stream(Page.values()).map(p -> (MenuItem) Menus.choice(p.title, p == page, () -> show(p))).toList();
    }

    // ------------------------------------------------------------------ the pages

    private Made made(Page p) {
        return made.computeIfAbsent(p, x -> {
            Form f = pages.form(p);
            VBox box = new VBox(Texts.page(p.title), f);
            box.getStyleClass().add("jl-settings-page");
            return new Made(box, f);
        });
    }

    private void show(Page p) {
        page = p;
        chooser.setText(p.title);
        filling = true;
        list.getSelectionModel().select(p);
        filling = false;
        if (hits.isEmpty()) {
            content.getChildren().setAll(made(p).node());
            scroll.setVvalue(0);
        } else if (hits.containsKey(p)) {
            scroll.applyCss();
            scroll.layout();
            double more = content.getHeight() - scroll.getViewportBounds().getHeight();
            scroll.setVvalue(more <= 0 ? 0 : Math.min(1, made(p).node().getBoundsInParent().getMinY() / more));
        }
    }

    private void filter() {
        String text = search.getText().strip().toLowerCase(Locale.ROOT);
        List<String> words = List.of(text.split("\\s+"));
        hits.clear();
        if (text.isEmpty()) {
            made.values().forEach(m -> m.form().filter(t -> true));
            list(List.of(Page.values()));
            state.showContent();
            show(page);
            return;
        }
        for (Page p : Page.values()) {
            int n = made(p).form().filter(t -> {
                String all = (p.title + " " + t).toLowerCase(Locale.ROOT);
                return words.stream().allMatch(all::contains);
            });
            if (n > 0) {
                hits.put(p, n);
            }
        }
        list(List.copyOf(hits.keySet()));
        content.getChildren().setAll(hits.keySet().stream().map(p -> (Node) made(p).node()).toList());
        scroll.setVvalue(0);
        if (hits.isEmpty()) {
            state.showEmpty("search", "No setting and no shortcut has these words.", "Show All Settings", search::clear);
        } else {
            state.showContent();
        }
    }

    private void list(List<Page> now) {
        filling = true;
        if (!list.getItems().equals(now)) {
            list.getItems().setAll(now);
        }
        list.refresh(); // the counts
        list.getSelectionModel().select(now.contains(page) ? page : null);
        filling = false;
    }

    /** A setting was changed, here or elsewhere. */
    void refresh() {
        pages.refresh();
    }

    // ------------------------------------------------------------------ as a tab

    @Override
    public Object input() {
        return input;
    }

    @Override
    public Glyph glyph() {
        return Glyph.icon("settings");
    }

    @Override
    public String name() {
        return "Settings";
    }

    @Override
    public String where() {
        return "";
    }

    @Override
    public String tip() {
        return "Settings of JavaLens. They are kept in " + pages.file();
    }

    @Override
    public Node node() {
        return node;
    }

    @Override
    public void focus() {
        search.requestFocus();
    }

    @Override
    public void show(Place p) {
        if (p instanceof Place.Left l && Page.of(l.view()) != null) {
            page = Page.of(l.view());
            if (search.getText().isEmpty()) {
                show(page);
            } else {
                search.clear();
            }
        }
    }

    @Override
    public Place place() {
        return SettingsContribution.at(page);
    }
}
