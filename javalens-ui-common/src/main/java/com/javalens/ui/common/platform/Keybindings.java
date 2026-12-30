package com.javalens.ui.common.platform;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;

/**
 * Which keys run which command: a preset (IntelliJ IDEA, Eclipse, JD-GUI) with the user's own
 * changes on top. Both desktop UIs read the presets from here. Shift Shift is not in the list,
 * because it is not a key with modifiers.
 */
public final class Keybindings {
    /** A set of keys to start from. */
    public enum Preset {
        INTELLIJ("intellij", "IntelliJ IDEA"), ECLIPSE("eclipse", "Eclipse"), JDGUI("jdgui", "JD-GUI");

        private final String id;
        private final String label;

        Preset(String id, String label) {
            this.id = id;
            this.label = label;
        }

        /** As stored in the settings. */
        public String id() {
            return id;
        }

        public String label() {
            return label;
        }

        public static Preset of(String id) {
            for (Preset p : values()) {
                if (p.id.equals(id)) {
                    return p;
                }
            }
            return INTELLIJ;
        }
    }

    /** The command of Shift Shift, in every preset. */
    public static final String QUICK_SEARCH = "searchEverywhere";
    /** Commands the Swing UI doesn't have, so its Keymap leaves them out. */
    public static final Set<String> ONLY_NEW_UI = Set.of("hideView", "showSource", "showBytecode", "showHex", "nextTab", "previousTab", "showUsages", "callees", "callTrace", "zenMode");

    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private Preset preset;
    private Map<String, List<Shortcut>> keys = Map.of();
    private Map<Shortcut, String> commands = Map.of();

    public Keybindings(Preset preset, Map<String, List<String>> own) {
        use(preset, own);
    }

    /**
     * Switches the keys at once.
     *
     * @param own command id → its keys, replacing those of the preset; an empty list takes them away.
     *            A key that is given to a command here is taken from the one that has it in the preset.
     */
    public void use(Preset p, Map<String, List<String>> own) {
        Map<String, List<Shortcut>> k = of(p);
        Map<String, List<Shortcut>> mine = new LinkedHashMap<>();
        own.forEach((id, texts) -> mine.put(id, texts.stream().flatMap(t -> readable(t).stream()).toList()));
        Set<Shortcut> taken = mine.values().stream().flatMap(List::stream).collect(Collectors.toSet());
        k.replaceAll((id, list) -> list.stream().filter(s -> !taken.contains(s)).toList());
        k.putAll(mine);
        Map<Shortcut, String> c = new LinkedHashMap<>();
        k.forEach((id, list) -> list.forEach(s -> c.putIfAbsent(s, id)));
        preset = p;
        keys = k;
        commands = c;
        listeners.forEach(Runnable::run);
    }

    /** Settings can be edited by hand; a key that nobody can press is passed over. */
    private static Optional<Shortcut> readable(String text) {
        try {
            return Optional.of(Shortcut.parse(text));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    public Preset preset() {
        return preset;
    }

    public void onChange(Runnable r) {
        listeners.add(r);
    }

    public List<Shortcut> of(String command) {
        return keys.getOrDefault(command, List.of());
    }

    /** The key to show beside a command, or null when it has none. */
    public String text(String command) {
        List<Shortcut> l = of(command);
        return !l.isEmpty() ? l.get(0).text() : command.equals(QUICK_SEARCH) ? "Shift Shift" : null;
    }

    /** The command a key runs, or null. */
    public String command(Shortcut s) {
        return commands.get(s);
    }

    /** Keys that more than one command asks for: key → command ids. */
    public Map<Shortcut, List<String>> clashes() {
        Map<Shortcut, List<String>> by = new LinkedHashMap<>();
        keys.forEach((id, list) -> list.forEach(s -> by.computeIfAbsent(s, x -> new ArrayList<>()).add(id)));
        return by.entrySet().stream().filter(e -> e.getValue().size() > 1)
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue, (a, b) -> a, LinkedHashMap::new));
    }

    // ------------------------------------------------------------------ the presets

    /** Command id → keys of a preset, in the order of the keymap page. */
    public static Map<String, List<Shortcut>> of(Preset p) {
        Map<String, List<Shortcut>> m = new LinkedHashMap<>();
        set(m, "open", "Ctrl+O");
        set(m, "gotoClass", "Ctrl+N");
        set(m, "gotoFile", "Ctrl+Shift+N");
        set(m, "gotoSymbol", "Ctrl+Alt+Shift+N");
        set(m, "declaration", "Ctrl+B");
        set(m, "usages", "Alt+F7");
        set(m, "implementation", "Ctrl+Alt+B");
        set(m, "structurePopup", "Ctrl+F12");
        set(m, "gotoLine", "Ctrl+G");
        set(m, "find", "Ctrl+F");
        set(m, "findInFiles", "Ctrl+Shift+F");
        set(m, "searchPool", "Ctrl+Shift+S"); // JD-GUI's Search
        set(m, "recent", "Ctrl+E");
        set(m, "back", "Ctrl+Alt+Left");
        set(m, "forward", "Ctrl+Alt+Right");
        set(m, "switchEngine", "Alt+E");
        set(m, "toggleBytecode", "Ctrl+Shift+B");
        set(m, "typeHierarchy", "Ctrl+H");
        set(m, "callHierarchy", "Ctrl+Alt+H");
        set(m, "compare", "Ctrl+Alt+D");
        set(m, "bookmark", "F11");
        set(m, "closeTab", "Ctrl+F4");
        set(m, "pasteTrace", "Ctrl+Shift+V");
        set(m, "tw.project", "Alt+1");
        set(m, "tw.bookmarks", "Alt+2");
        set(m, "tw.strings", "Alt+3");
        set(m, "tw.security", "Alt+4");
        set(m, "tw.structure", "Alt+7");
        set(m, "tw.log", "Alt+0");
        set(m, "settings", "Ctrl+Alt+S");
        set(m, "selectInProject", "Alt+F1");
        set(m, "zoomIn", "Ctrl+=", "Ctrl++");
        set(m, "zoomOut", "Ctrl+-");
        set(m, "zoomReset", "Ctrl+0");
        set(m, "findNext", "F3");
        set(m, "findPrev", "Shift+F3");
        set(m, "reopenClosedTab", "Ctrl+Shift+T");
        set(m, "splitRight", "Ctrl+\\");
        set(m, "copyReference", "Ctrl+Alt+Shift+C");
        set(m, "quickInfo", "Ctrl+Q");
        set(m, "realign", "Ctrl+Alt+L");
        set(m, "toggleSource", "Ctrl+Alt+J");
        set(m, "hideView", "Shift+Esc");
        set(m, "showSource", "Ctrl+1");
        set(m, "showBytecode", "Ctrl+2");
        set(m, "showHex", "Ctrl+3");
        set(m, "nextTab", "Ctrl+Tab");
        set(m, "previousTab", "Ctrl+Shift+Tab");
        set(m, "showUsages", "Ctrl+Alt+F7");
        set(m, "callees", "Ctrl+Alt+Shift+H");
        set(m, "callTrace", "Ctrl+Shift+H");
        set(m, "zenMode", "Ctrl+Alt+Z");
        if (p == Preset.ECLIPSE) {
            set(m, "gotoClass", "Ctrl+Shift+T");
            set(m, "gotoFile", "Ctrl+Shift+R");
            set(m, "declaration", "F3");
            set(m, "usages", "Ctrl+Shift+G");
            set(m, "implementation", "Ctrl+T");
            set(m, "structurePopup", "Ctrl+O");
            set(m, "open", "Ctrl+Alt+Shift+O");
            set(m, "gotoLine", "Ctrl+L");
            set(m, "findInFiles", "Ctrl+H");
            set(m, "typeHierarchy", "F4");
            set(m, "back", "Alt+Left");
            set(m, "forward", "Alt+Right");
            set(m, "closeTab", "Ctrl+W");
            // F3 is Open Declaration and Ctrl+Shift+T Open Type in Eclipse.
            set(m, "findNext", "Ctrl+K");
            set(m, "findPrev", "Ctrl+Shift+K");
            m.remove("reopenClosedTab");
            m.remove("copyReference");
            set(m, "quickInfo", "F2");
        } else if (p == Preset.JDGUI) {
            m.remove("reopenClosedTab"); // Ctrl+Shift+T is Open Type in JD-GUI
            // JD-GUI's own shortcuts, beside the IntelliJ ones.
            set(m, "gotoClass", "Ctrl+N", "Ctrl+Shift+T");
            set(m, "typeHierarchy", "Ctrl+H", "F4");
            set(m, "gotoLine", "Ctrl+G", "Ctrl+L");
            set(m, "gotoSymbol", "Ctrl+Alt+Shift+N", "Ctrl+Shift+F");
            // Ctrl+Shift+F is JD-GUI's symbol search, so Find in Files moves.
            set(m, "findInFiles", "Ctrl+Alt+Shift+F");
            set(m, "closeTab", "Ctrl+F4", "Ctrl+W");
        }
        return m;
    }

    private static void set(Map<String, List<Shortcut>> m, String id, String... keys) {
        m.put(id, List.of(keys).stream().map(Shortcut::parse).toList());
    }
}
