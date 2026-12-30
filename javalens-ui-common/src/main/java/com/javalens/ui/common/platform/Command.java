package com.javalens.ui.common.platform;

import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Something the user can do, described once. The menu bar, context menus, buttons, quick search,
 * the keymap and the demo script all come from this description, so they can't disagree.
 */
public final class Command {
    /** The menus of the menu bar. The letter after the underscore opens it with Alt. */
    public enum Menu {
        FILE("_File"), EDIT("_Edit"), VIEW("_View"), NAVIGATE("_Navigate"), SEARCH("_Search"), TOOLS("_Tools"), HELP("_Help");

        private final String label;

        Menu(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        public String plain() {
            return label.replace("_", "");
        }
    }

    private final String id;
    private final String label;
    private String icon;
    private Menu menu;
    private int section;
    private int position;
    private List<ContextKey> needs = List.of();
    private Supplier<String> blocked = () -> null;
    private Runnable action = () -> { };
    private BooleanSupplier on;
    private boolean choice;
    private Supplier<List<Command>> children;
    private String key;

    private Command(String id, String label) {
        this.id = id;
        this.label = label;
    }

    /** @param label as in the menu; "…" at the end when it asks something first */
    public static Command of(String id, String label, Runnable action) {
        Command c = new Command(id, label);
        c.action = action;
        return c;
    }

    /** A sub menu. Its commands are asked for each time it opens. */
    public static Command menu(String id, String label, Supplier<List<Command>> children) {
        Command c = new Command(id, label);
        c.children = children;
        return c;
    }

    public Command icon(String name) {
        icon = name;
        return this;
    }

    /** A key that lists and texts handle themselves, such as Ctrl+C. It is only shown beside the command. */
    public Command shownKey(String text) {
        key = text;
        return this;
    }

    /** Its place in the menu bar: sections are separated by lines, positions sort within one. */
    public Command in(Menu m, int section, int position) {
        this.menu = m;
        this.section = section;
        this.position = position;
        return this;
    }

    /** Runs only while all of these are so. */
    public Command needs(ContextKey... keys) {
        needs = List.of(keys);
        return this;
    }

    /** @param reason why it can't run now, or null when it can */
    public Command blockedWhen(Supplier<String> reason) {
        blocked = reason;
        return this;
    }

    /** Shows a check mark while something is on. */
    public Command checked(BooleanSupplier on) {
        this.on = on;
        return this;
    }

    /** One of several, exactly one of which is on. */
    public Command choice(BooleanSupplier on) {
        this.on = on;
        choice = true;
        return this;
    }

    // ------------------------------------------------------------------ what others read

    public String id() {
        return id;
    }

    public String label() {
        return label;
    }

    /** Icon name, or null. */
    public String icon() {
        return icon;
    }

    /** See {@link #shownKey}; null for almost all commands. */
    public String shownKey() {
        return key;
    }

    /** Its menu, or null when it is not in the menu bar. */
    public Menu menu() {
        return menu;
    }

    public int section() {
        return section;
    }

    public int position() {
        return position;
    }

    public boolean isMenu() {
        return children != null;
    }

    public List<Command> children() {
        return children == null ? List.of() : children.get();
    }

    public boolean isCheck() {
        return on != null && !choice;
    }

    public boolean isChoice() {
        return choice;
    }

    public boolean isOn() {
        return on != null && on.getAsBoolean();
    }

    /** Why it can't run now, or null when it can. */
    public String unavailable(ContextKeys context) {
        String missing = context.missing(needs);
        return missing != null ? missing : blocked.get();
    }

    void run() {
        action.run();
    }

    @Override
    public String toString() {
        return id;
    }
}
