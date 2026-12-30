package com.javalens.ui.common.platform;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Changes to single shortcuts. They stay when another preset is chosen. UI thread only. */
public final class OwnKeys {
    /** What these do is the same in every program, and lists and texts handle them themselves. */
    private static final Set<String> FIXED = Set.of("Ctrl+A", "Ctrl+C", "Ctrl+V", "Ctrl+X", "Ctrl+Z", "Alt+F4", "Ctrl+Enter");
    private static final int F1 = 112;
    private static final int F12 = 123;

    private final Preferences preferences;
    private final Keybindings keys;

    public OwnKeys(Preferences preferences, Keybindings keys) {
        this.preferences = preferences;
        this.keys = keys;
    }

    /** Why a key can't be a shortcut, or null when it can. */
    public static String refuse(Shortcut s) {
        if (FIXED.contains(s.text())) {
            return s.text() + " already has a meaning in every list and text";
        }
        return s.ctrl() || s.alt() || s.key() >= F1 && s.key() <= F12 ? null : "Hold Ctrl or Alt as well, or use a function key";
    }

    public boolean isChanged(String command) {
        return own().containsKey(command);
    }

    /** How many commands have keys of their own. */
    public int count() {
        return own().size();
    }

    /**
     * Gives a key to a command. Whoever had it loses it.
     *
     * @param also keeps the keys the command has now as well
     */
    public void set(String command, Shortcut s, boolean also) {
        List<Shortcut> now = new ArrayList<>(List.of(s));
        if (also) {
            keys.of(command).stream().filter(k -> !k.equals(s)).forEach(now::add);
        }
        put(command, now);
    }

    public void remove(String command) {
        put(command, List.of());
    }

    private void put(String command, List<Shortcut> now) {
        List<String> texts = now.stream().map(Shortcut::text).toList();
        boolean asInPreset = now.equals(Keybindings.of(keys.preset()).getOrDefault(command, List.of()));
        preferences.change(p -> {
            Map<String, List<String>> own = p.ownKeys;
            own.entrySet().removeIf(e -> !e.getKey().equals(command) && e.getValue().stream().anyMatch(texts::contains) && !takeAway(e, texts));
            if (asInPreset) {
                own.remove(command);
            } else {
                own.put(command, new ArrayList<>(texts));
            }
        });
    }

    /** False when nothing is left, so the command gets back what the preset gives it. */
    private static boolean takeAway(Map.Entry<String, List<String>> e, List<String> texts) {
        e.setValue(new ArrayList<>(e.getValue().stream().filter(k -> !texts.contains(k)).toList()));
        return !e.getValue().isEmpty();
    }

    /** The keys of the preset again. */
    public void reset(String command) {
        preferences.change(p -> p.ownKeys.remove(command));
    }

    public void resetAll() {
        preferences.change(p -> p.ownKeys.clear());
    }

    private Map<String, List<String>> own() {
        return preferences.get().ownKeys;
    }
}
