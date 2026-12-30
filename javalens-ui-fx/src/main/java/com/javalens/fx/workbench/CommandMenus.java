package com.javalens.fx.workbench;

import com.javalens.fx.components.Buttons;
import com.javalens.fx.components.Menus;
import com.javalens.ui.common.platform.Command;
import com.javalens.ui.common.platform.Commands;
import com.javalens.ui.common.platform.Keybindings;
import javafx.scene.control.Button;
import javafx.scene.control.MenuItem;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Menus and buttons for commands: name, icon, key and why one can't run come from the command. */
public final class CommandMenus {
    private final Commands commands;
    private final Keybindings keys;

    CommandMenus(Commands commands, Keybindings keys) {
        this.commands = commands;
        this.keys = keys;
    }

    /** The items of a menu, with a line between its sections. */
    List<MenuItem> menu(Command.Menu m) {
        List<MenuItem> items = new ArrayList<>();
        for (List<Command> section : commands.menu(m)) {
            if (!items.isEmpty()) {
                items.add(Menus.line());
            }
            section.forEach(c -> items.add(item(c)));
        }
        return items;
    }

    /** Items for a context menu; null stands for a line. */
    public List<MenuItem> items(String... ids) {
        return Arrays.stream(ids).map(id -> id == null ? Menus.line() : item(id)).toList();
    }

    public MenuItem item(String id) {
        return item(commands.get(id));
    }

    public MenuItem item(Command c) {
        String reason = commands.unavailable(c);
        if (c.isMenu() && reason == null) {
            return Menus.sub(c.icon(), c.label(), c.children().stream().map(this::item).toList());
        }
        MenuItem i = plain(c);
        i.setMnemonicParsing(false); // a label can hold the name of a file
        return Menus.unavailable(i, reason);
    }

    private MenuItem plain(Command c) {
        if (c.isCheck()) {
            return Menus.check(c.label(), c.isOn(), on -> commands.run(c), key(c.id()));
        }
        if (c.isChoice()) {
            return Menus.choice(c.label(), c.isOn(), key(c.id()), () -> commands.run(c));
        }
        return Menus.item(c.icon(), c.label(), key(c.id()), () -> commands.run(c));
    }

    /** An icon button for a command. */
    public Button button(String id) {
        Command c = commands.get(id);
        return Buttons.icon(c.icon(), c.label(), key(id), () -> commands.run(c));
    }

    /** The key shown beside a command, or null. */
    public String key(String id) {
        String text = keys.text(id);
        return text != null || !commands.has(id) ? text : commands.get(id).shownKey();
    }
}
