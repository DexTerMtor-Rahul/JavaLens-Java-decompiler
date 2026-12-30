package com.javalens.fx.features.log;

import com.javalens.fx.components.Buttons;
import com.javalens.fx.components.Dialog;
import com.javalens.fx.components.Fields;
import com.javalens.fx.components.Menus;
import com.javalens.fx.components.RowActions;
import com.javalens.fx.components.RowContent;
import com.javalens.fx.components.Rows;
import com.javalens.fx.components.StateView;
import com.javalens.fx.workbench.ViewContent;
import com.javalens.fx.workbench.Workbench;
import com.javalens.ui.common.platform.Messages;
import com.javalens.ui.common.platform.Messages.Entry;
import com.javalens.ui.common.platform.Messages.Level;
import javafx.scene.Node;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;

import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

/** The Log panel, newest message last. It follows new messages while the last one is in view. */
final class LogView implements ViewContent {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final Workbench workbench;
    private final Messages messages;
    /** Which messages to show, by how bad they are. */
    private enum Show {
        ALL("All messages", Level.INFO), PROBLEMS("Warnings and errors", Level.WARNING), ERRORS("Errors", Level.ERROR);

        private final String label;
        private final Level least;

        Show(String label, Level least) {
            this.label = label;
            this.least = least;
        }

        boolean has(Entry e) {
            return e.level().compareTo(least) >= 0;
        }
    }

    private final ListView<Entry> rows;
    private final StateView node;
    private final MenuButton filter = Buttons.dropDown(Show.ALL.label, "filter", "Which messages to show", this::choices);
    private Show show = Show.ALL;

    LogView(Workbench w) {
        workbench = w;
        messages = w.services().messages();
        rows = Rows.list("Log", LogView::row, new RowActions<Entry>()
                .onOpen(this::details).menu(this::menu).copy(LogView::text).onEscape(w.editors()::focus).many());
        node = new StateView(rows);
        filter.getStyleClass().add("flat");
        rows.getItems().setAll(messages.entries());
        messages.add(new Messages.Listener() {
            @Override
            public void logged(Entry e) {
                if (!show.has(e) || rows.getItems().contains(e)) {
                    return; // it can be there already when the panel is new
                }
                boolean follow = Rows.isAtEnd(rows);
                rows.getItems().add(e);
                if (rows.getItems().size() > Messages.LIMIT) {
                    rows.getItems().remove(0);
                }
                if (follow) {
                    rows.scrollTo(rows.getItems().size() - 1);
                }
                showState();
            }

            @Override
            public void cleared() {
                rows.getItems().clear();
                showState();
            }
        });
        rows.scrollTo(rows.getItems().size() - 1);
        showState();
    }

    private List<MenuItem> choices() {
        return Arrays.stream(Show.values()).map(s -> (MenuItem) Menus.choice(s.label, s == show, () -> show(s))).toList();
    }

    private void show(Show s) {
        show = s;
        filter.setText(s.label);
        Entry chosen = rows.getSelectionModel().getSelectedItem();
        rows.getItems().setAll(messages.entries().stream().filter(s::has).toList());
        int at = rows.getItems().indexOf(chosen);
        if (at >= 0) {
            rows.getSelectionModel().clearAndSelect(at);
        }
        rows.scrollTo(at >= 0 ? at : rows.getItems().size() - 1);
        showState();
    }

    private void showState() {
        if (rows.getItems().isEmpty() && show != Show.ALL) {
            node.showEmpty("log", show == Show.ERRORS ? "No errors." : "No warnings or errors.", "Show all messages", () -> show(Show.ALL));
        } else if (rows.getItems().isEmpty()) {
            node.showEmpty("log", "No messages yet.", null, null);
        } else {
            node.showContent();
        }
    }

    private static RowContent row(Entry e) {
        String first = e.text().lines().findFirst().orElse("");
        return RowContent.of(Workbench.tone(e.level()).glyph(), first).detail(TIME.format(e.time()) + (e.details() == null ? "" : "  ·  Enter shows details"))
                .tip(e.text());
    }

    private static String text(Entry e) {
        return TIME.format(e.time()) + "  " + e.level() + "  " + e.text() + (e.details() == null ? "" : "\n" + e.details());
    }

    private boolean details(Entry e) {
        if (e.details() == null) {
            return false;
        }
        workbench.ask(new Dialog(e.text(), Fields.report("Details", e.details())).wide().cancel("Close")
                .primary("Copy", () -> Rows.copy(text(e))));
        return true;
    }

    private List<MenuItem> menu(List<Entry> chosen) {
        List<MenuItem> m = new ArrayList<>();
        Entry e = chosen.get(0);
        if (chosen.size() == 1) {
            m.add(Menus.unavailable(Menus.item("info", "Show Details", "Enter", () -> details(e)), e.details() == null ? "This message has no details" : null));
        }
        m.add(Menus.item("copy", "Copy", "Ctrl+C", () -> Rows.copy(chosen.stream().map(LogView::text).collect(Collectors.joining("\n")))));
        m.add(Menus.line());
        m.add(Menus.item("trash", "Clear Log", null, messages::clear));
        return m;
    }

    @Override
    public Node node() {
        return node;
    }

    @Override
    public List<Node> actions() {
        return List.of(filter, Buttons.icon("trash", "Clear Log", messages::clear));
    }

    @Override
    public void focus() {
        rows.requestFocus();
        if (rows.getSelectionModel().isEmpty() && !rows.getItems().isEmpty()) {
            rows.getSelectionModel().select(rows.getItems().size() - 1);
        }
    }
}
