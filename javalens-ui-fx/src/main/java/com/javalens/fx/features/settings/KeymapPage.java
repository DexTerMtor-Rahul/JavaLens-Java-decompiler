package com.javalens.fx.features.settings;

import com.javalens.fx.components.Availability;
import com.javalens.fx.components.Buttons;
import com.javalens.fx.components.Form;
import com.javalens.fx.components.Menus;
import com.javalens.fx.components.RowActions;
import com.javalens.fx.components.RowContent;
import com.javalens.fx.components.Rows;
import com.javalens.fx.components.Texts;
import com.javalens.fx.workbench.Workbench;
import com.javalens.ui.common.platform.Command;
import com.javalens.ui.common.platform.Commands;
import com.javalens.ui.common.platform.Keybindings;
import com.javalens.ui.common.platform.Keybindings.Preset;
import com.javalens.ui.common.platform.Messages;
import com.javalens.ui.common.platform.OwnKeys;
import com.javalens.ui.common.platform.Shortcut;
import javafx.beans.property.SimpleStringProperty;
import javafx.scene.control.Button;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuItem;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/** Every command with its keys. A key can be changed, taken away and given back. */
final class KeymapPage {
    /** @param menu where the command is, for the search and as a hint what it is about */
    private record Row(Command command, String menu) {
    }

    private final Workbench workbench;
    private final Binder bind;
    private final Keybindings keys;
    private final OwnKeys own;
    private final List<Row> all = new ArrayList<>();
    private final ListView<Row> list;
    private final SimpleStringProperty changed = new SimpleStringProperty();
    private final Button resetAll = Buttons.normal("Reset All", this::resetAll);
    private Predicate<String> fits = t -> true;

    KeymapPage(Workbench w, Binder bind) {
        workbench = w;
        this.bind = bind;
        keys = w.services().keys();
        own = new OwnKeys(w.services().preferences(), keys);
        list = Rows.list("Shortcuts", this::row, new RowActions<Row>().onOpen(this::change).menu(r -> menu(r.get(0))).onDelete(r -> remove(r.get(0)))
                .copy(r -> r.command().label() + "  " + text(r.command())).onEscape(w.editors()::focus));
        Commands c = w.services().commands();
        for (Command.Menu m : Command.Menu.values()) {
            c.menu(m).forEach(section -> section.forEach(x -> {
                if (!x.isMenu()) {
                    all.add(new Row(x, m.plain()));
                } else {
                    x.children().stream().filter(k -> c.has(k.id())).forEach(k -> all.add(new Row(k, m.plain())));
                }
            }));
        }
    }

    Form form() {
        bind.onRefresh(this::fill);
        fill();
        return new Form()
                .section("Preset")
                .row("Keymap", "The keys to start from. Changed shortcuts stay when you choose another one.",
                        bind.choice("Keymap", List.of(Preset.values()), Preset::label, s -> Preset.of(s.keymap), (s, v) -> s.keymap = v.id()))
                .alsoFoundBy("intellij eclipse jd-gui preset")
                .liveRow("Changed shortcuts", changed, resetAll).alsoFoundBy("reset default")
                .section("Shortcuts")
                .note("Double-click a command to change its key. Delete takes the key away.")
                .list(list, f -> {
                    fits = f;
                    fill();
                    return list.getItems().size();
                });
    }

    private void fill() {
        List<Row> now = all.stream().filter(r -> fits.test("Shortcuts " + r.command().label() + " " + r.menu() + " " + text(r.command()))).toList();
        if (!list.getItems().equals(now)) {
            list.getItems().setAll(now);
        }
        list.refresh();
        Rows.fit(list);
        changed.set(own.count() == 0 ? "None. The keys are those of the preset." : Texts.count(own.count(), "command has", "commands have") + " keys of your own.");
        Availability.set(resetAll, own.count() == 0 ? "No shortcut was changed" : null);
    }

    private RowContent row(Row r) {
        return RowContent.of(null, r.command().label()).detail(r.menu() + (own.isChanged(r.command().id()) ? "  ·  changed" : "")).atRight(text(r.command()));
    }

    /** All keys of a command. */
    private String text(Command c) {
        List<Shortcut> k = keys.of(c.id());
        if (!k.isEmpty()) {
            return k.stream().map(Shortcut::text).collect(Collectors.joining("   "));
        }
        String only = workbench.menus().key(c.id());
        return only == null ? "" : only;
    }

    /** Why the keys of a command can't be changed, or null. */
    private static String fixed(Command c) {
        return c.shownKey() == null ? null : c.shownKey() + " works in every list and text and can't be changed";
    }

    // ------------------------------------------------------------------ changing

    private boolean change(Row r) {
        Command c = r.command();
        if (fixed(c) != null) {
            workbench.services().messages().hint(c.label() + ": " + fixed(c));
            return true;
        }
        workbench.ask(new ShortcutDialog(c.label(), keys.of(c.id()), this::owner, (s, also) -> {
            Command before = owner(s);
            own.set(c.id(), s, also);
            workbench.services().messages().status(s.text() + " is now the key of " + plain(c) + (before == null || before == c ? "" : " and no longer of " + plain(before)));
        }).dialog());
        return true;
    }

    private Command owner(Shortcut s) {
        String id = keys.command(s);
        return id == null || !workbench.services().commands().has(id) ? null : workbench.services().commands().get(id);
    }

    private static String plain(Command c) {
        return c.label().replace("…", "");
    }

    private void remove(Row r) {
        Command c = r.command();
        String why = fixed(c) != null ? fixed(c) : keys.of(c.id()).isEmpty() ? "It has no key" : null;
        if (why != null) {
            workbench.services().messages().hint(plain(c) + ": " + why);
            return;
        }
        List<Shortcut> before = keys.of(c.id());
        own.remove(c.id());
        workbench.services().messages().toast(Messages.Level.INFO, plain(c) + " has no key any more", new Messages.Action("Undo", () -> {
            for (int i = before.size() - 1; i >= 0; i--) {
                own.set(c.id(), before.get(i), true);
            }
        }));
    }

    private void resetAll() {
        own.resetAll();
        workbench.services().messages().status("The keys are those of " + keys.preset().label() + " again");
    }

    private List<MenuItem> menu(Row r) {
        Command c = r.command();
        return List.of(
                Menus.unavailable(Menus.item("keyboard", "Change…", "Enter", () -> change(r)), fixed(c)),
                Menus.unavailable(Menus.item("trash", "Remove Key", "Delete", () -> remove(r)), fixed(c) != null ? fixed(c) : keys.of(c.id()).isEmpty() ? "It has no key" : null),
                Menus.unavailable(Menus.item("refresh", "Reset to Preset", null, () -> own.reset(c.id())), own.isChanged(c.id()) ? null : "It was not changed"));
    }
}
