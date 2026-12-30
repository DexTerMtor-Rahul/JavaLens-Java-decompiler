package com.javalens.ui.common.platform;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.BiConsumer;

/** Every {@link Command}, by id. UI thread only. */
public final class Commands {
    private final Map<String, Command> byId = new LinkedHashMap<>();
    private final ContextKeys context;
    private BiConsumer<Command, String> onBlocked = (c, reason) -> { };

    public Commands(ContextKeys context) {
        this.context = context;
    }

    public void add(Command... commands) {
        for (Command c : commands) {
            if (byId.putIfAbsent(c.id(), c) != null) {
                throw new IllegalStateException("Two commands are called " + c.id());
            }
        }
    }

    public boolean has(String id) {
        return byId.containsKey(id);
    }

    public Command get(String id) {
        Command c = byId.get(id);
        if (c == null) {
            throw new IllegalArgumentException("No command is called " + id);
        }
        return c;
    }

    public List<Command> all() {
        return List.copyOf(byId.values());
    }

    /** A menu of the menu bar, section by section. */
    public List<List<Command>> menu(Command.Menu m) {
        Map<Integer, List<Command>> sections = new TreeMap<>();
        for (Command c : byId.values()) {
            if (c.menu() == m) {
                sections.computeIfAbsent(c.section(), x -> new ArrayList<>()).add(c);
            }
        }
        sections.values().forEach(s -> s.sort(Comparator.comparingInt(Command::position)));
        return List.copyOf(sections.values());
    }

    /** Why a command can't run now, or null when it can. */
    public String unavailable(Command c) {
        return c.unavailable(context);
    }

    public boolean run(String id) {
        return run(get(id));
    }

    /** Runs a command. When it can't run now, the reason is shown instead, so no key press is lost silently. */
    public boolean run(Command c) {
        String reason = unavailable(c);
        if (reason != null) {
            onBlocked.accept(c, reason);
            return false;
        }
        c.run();
        return true;
    }

    /** Shows why a command didn't run. */
    public void setOnBlocked(BiConsumer<Command, String> c) {
        onBlocked = c;
    }
}
