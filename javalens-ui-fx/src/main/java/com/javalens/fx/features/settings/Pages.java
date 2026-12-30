package com.javalens.fx.features.settings;

import com.javalens.api.decompile.DecompilerEngine;
import com.javalens.api.decompile.DecompilerEngine.EngineOption;
import com.javalens.api.vfs.ArchiveExtensions;
import com.javalens.core.JavaLens;
import com.javalens.core.PluginLoader.Plugin;
import com.javalens.core.Settings;
import com.javalens.fx.components.Availability;
import com.javalens.fx.components.Buttons;
import com.javalens.fx.components.ChoiceBar;
import com.javalens.fx.components.Chips;
import com.javalens.fx.components.Explorer;
import com.javalens.fx.components.Fields;
import com.javalens.fx.components.Form;
import com.javalens.fx.components.ThemePicture;
import com.javalens.fx.components.Tone;
import com.javalens.fx.workbench.Workbench;
import com.javalens.ui.common.platform.Messages;
import com.javalens.ui.common.theme.ThemePalette;
import javafx.scene.control.Button;
import javafx.scene.control.TextArea;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** What is on the pages. Every setting says what it does and, if it isn't at once, when it takes effect. */
final class Pages {
    private static final String NEXT_OPEN = " Counts for archives you open from now on.";
    private static final Map<String, String> NUMBERS = new LinkedHashMap<>();

    static {
        NUMBERS.put("both", "Original and decompiled");
        NUMBERS.put("original", "Original, as in stack traces");
        NUMBERS.put("decompiled", "Decompiled");
    }

    private final Workbench workbench;
    private final JavaLens lens;
    private final Binder bind;

    Pages(Workbench w) {
        workbench = w;
        lens = w.services().lens();
        bind = new Binder(w.services().preferences());
    }

    Form form(Page p) {
        return switch (p) {
            case APPEARANCE -> appearance();
            case EDITOR -> editor();
            case ENGINES -> engines();
            case SEARCH -> search();
            case FILES -> files();
            case SOURCES -> sources();
            case STORAGE -> new StoragePage(workbench, bind).form();
            case KEYMAP -> new KeymapPage(workbench, bind).form();
            case PLUGINS -> plugins();
        };
    }

    void refresh() {
        bind.refresh();
    }

    Path file() {
        return lens.home().settingsFile();
    }

    private Button command(String id, String text) {
        return Buttons.normal(text, workbench.services().commands().get(id).icon(), () -> workbench.services().commands().run(id));
    }

    /** Opens a folder of JavaLens, which may not have been needed yet. */
    static void showFolder(Workbench w, Path folder) {
        try {
            Files.createDirectories(folder);
            if (Explorer.show(folder)) {
                return;
            }
        } catch (IOException e) {
            // said below
        }
        w.services().messages().toast(Messages.Level.ERROR, "Can't open the folder " + folder, null);
    }

    // ------------------------------------------------------------------ appearance, editor

    private Form appearance() {
        ChoiceBar<ThemePalette> theme = ChoiceBar.pictures("Theme");
        for (ThemePalette p : ThemePalette.ALL) {
            theme.add(p, new ThemePicture(p), p.name());
        }
        theme.setValue(ThemePalette.byName(bind.settings().theme));
        theme.valueProperty().addListener((o, was, now) -> {
            if (now != ThemePalette.byName(bind.settings().theme)) {
                workbench.services().preferences().change(s -> s.theme = now.id());
            }
        });
        bind.onRefresh(() -> theme.setValue(ThemePalette.byName(bind.settings().theme)));
        return new Form()
                .section("Theme").wide("dark black light white high contrast colours", theme)
                .section("Text and rows")
                .row("Soft letters", "Letters are smoothed with shades of their own colour. Off: with ClearType of Windows, which looks sharper and harder.",
                        bind.onOff("Soft letters", s -> s.softText, (s, v) -> s.softText = v)).alsoFoundBy("font sharp blurry smooth cleartype antialiasing")
                .row("Compact rows", "Lower rows and buttons, so more fits on the screen.",
                        bind.onOff("Compact rows", s -> s.compactRows, (s, v) -> s.compactRows = v)).alsoFoundBy("density small")
                .section("Project")
                .row("Show the JDK runtime", "The classes of the Java that JavaLens runs with, below the open archives.",
                        bind.onOff("Show the JDK runtime", s -> s.showJdkRuntime, (s, v) -> s.showJdkRuntime = v));
    }

    private Form editor() {
        return new Form()
                .section("Text")
                .row("Font size", "Of all code. Ctrl and the mouse wheel change it too.",
                        bind.number("Font size", 8, 40, 1, "px", s -> s.editorFontSize, (s, v) -> s.editorFontSize = v)).alsoFoundBy("zoom")
                .row("Line numbers", "Click the numbers beside the code to change this as well.", bind.choice("Line numbers", List.copyOf(NUMBERS.keySet()), NUMBERS::get,
                        s -> NUMBERS.containsKey(s.lineNumbers) ? s.lineNumbers : "both", (s, v) -> s.lineNumbers = v))
                .section("Code")
                .row("Folding", "Arrows beside members, imports and comments that hide them.",
                        bind.onOff("Folding", s -> s.codeFolding, (s, v) -> s.codeFolding = v)).alsoFoundBy("collapse")
                .row("Fold the imports", "When a class opens. Counts for the next one you open.",
                        bind.onOff("Fold the imports", s -> s.foldImports, (s, v) -> s.foldImports = v))
                .row("Indent guides", "A thin line for each level of blocks.",
                        bind.onOff("Indent guides", s -> s.indentGuides, (s, v) -> s.indentGuides = v))
                .row("Matching brackets", "Marks both brackets of a pair when the caret is at one.",
                        bind.onOff("Matching brackets", s -> s.bracketPairs, (s, v) -> s.bracketPairs = v))
                .section("Finding your way")
                .row("Sticky header", "The class and method around the first visible line stay at the top.",
                        bind.onOff("Sticky header", s -> s.stickyScroll, (s, v) -> s.stickyScroll = v)).alsoFoundBy("sticky scroll")
                .row("Lines of the sticky header", "At most so many.",
                        bind.number("Lines of the sticky header", 1, 10, 1, "lines", s -> s.stickyMaxLines, (s, v) -> s.stickyMaxLines = v)).alsoFoundBy("sticky scroll")
                .row("Minimap", "The whole file, small, at the right edge.",
                        bind.onOff("Minimap", s -> s.showMinimap, (s, v) -> s.showMinimap = v))
                .section("Quick info")
                .row("When the pointer rests on a name", "Shows its declaration in a small card. " + key("quickInfo") + " does the same at the caret.",
                        bind.onOff("Quick info when the pointer rests on a name", s -> s.hoverInfo, (s, v) -> s.hoverInfo = v)).alsoFoundBy("hover tooltip")
                .row("Delay", "How long the pointer has to rest there.",
                        bind.number("Delay of the quick info", 100, 5000, 100, "ms", s -> s.hoverDelayMs, (s, v) -> s.hoverDelayMs = v)).alsoFoundBy("hover")
                .section("Tabs and speed")
                .row("Tabs in several rows", "Off: one row that scrolls.",
                        bind.onOff("Tabs in several rows", s -> s.wrapTabs, (s, v) -> s.wrapTabs = v)).alsoFoundBy("wrap")
                .row("Prepare neighbouring classes", "Decompiles the classes beside the open one in the background, so they open at once.",
                        bind.onOff("Prepare neighbouring classes", s -> s.prewarmNeighbours, (s, v) -> s.prewarmNeighbours = v)).alsoFoundBy("prewarm pre-warm");
    }

    private String key(String command) {
        String k = workbench.menus().key(command);
        return k == null ? "Quick Info in the View menu" : k;
    }

    // ------------------------------------------------------------------ decompiler

    private Form engines() {
        List<DecompilerEngine> java = lens.engines().javaEngines();
        Form f = new Form()
                .section("For every class")
                .row("Default engine", "Counts for tabs you open from now on. An open class has its own choice above the code.",
                        bind.choice("Default engine", java.stream().map(DecompilerEngine::id).toList(),
                                id -> lens.engines().byId(id).map(DecompilerEngine::displayName).orElse(id), s -> s.engine, (s, v) -> s.engine = v))
                .row("Time for a class", "When an engine needs longer, the next one is tried. \"Give it more time\" above the code waits up to two minutes.",
                        bind.number("Time for a class", 500, 120_000, 500, "ms", s -> (int) s.decompileBudgetMillis, (s, v) -> s.decompileBudgetMillis = v))
                .alsoFoundBy("timeout budget slow")
                .row("Open tabs", "Decompiles the open classes again with the default engine and the options below.",
                        command("redecompile", "Decompile Again"));
        for (DecompilerEngine e : lens.engines().all()) {
            if (e.options().isEmpty()) {
                continue;
            }
            f.section(e.displayName() + " " + e.version());
            for (EngineOption o : e.options()) {
                f.row(o.label(), o.description() == null || o.description().isBlank() ? null : o.description(),
                        bind.onOff(o.label(), s -> isOn(s.optionsFor(e.id()).getOrDefault(o.key(), o.defaultValue())), (s, v) -> set(s, e, o, v)));
            }
        }
        return f;
    }

    private static boolean isOn(String value) {
        return value.equals("1") || value.equals("true");
    }

    /** Only what differs from the default is kept. */
    private static void set(Settings s, DecompilerEngine e, EngineOption o, boolean on) {
        Map<String, String> m = new LinkedHashMap<>(s.optionsFor(e.id()));
        if (isOn(o.defaultValue()) == on) {
            m.remove(o.key());
        } else {
            boolean words = o.defaultValue().equals("true") || o.defaultValue().equals("false");
            m.put(o.key(), words ? String.valueOf(on) : on ? "1" : "0");
        }
        s.engineOptions.put(e.id(), m);
    }

    // ------------------------------------------------------------------ search, files

    private Form search() {
        Button clear = Buttons.normal("Clear", "trash", () -> workbench.services().preferences().change(s -> s.searchHistory.clear()));
        Runnable state = () -> Availability.set(clear, bind.settings().searchHistory.isEmpty() ? "Nothing was searched for yet" : null);
        state.run();
        bind.onRefresh(state);
        return new Form()
                .section("Search")
                .row("Include libraries", "The same switch as in the search, the hierarchy and the usages.",
                        bind.onOff("Include libraries", s -> s.includeLibrariesInSearch, (s, v) -> s.includeLibrariesInSearch = v))
                .row("Remember searches", "The last 20, for the search panel and for quick search.",
                        bind.onOff("Remember searches", s -> s.keepSearchHistory, (s, v) -> s.keepSearchHistory = v)).alsoFoundBy("history privacy")
                .row("Search history", "What was searched for so far.", clear)
                .section("Index")
                .row("Indexes of the open archives", "Reads all of them again. Only needed when a search misses something that is there.",
                        command("rebuildIndex", "Rebuild…"))
                .note("The indexes are kept with the other caches, see Storage.");
    }

    private Form files() {
        String builtIn = ArchiveExtensions.BUILT_IN.stream().map(x -> "." + x).collect(Collectors.joining(", "));
        return new Form()
                .section("Archives")
                .row("More archive types", "File name endings that open like a JAR, for example bar, osgi." + NEXT_OPEN,
                        bind.text("More archive types", "bar, osgi", x -> wrongEnding(endings(x)), s -> String.join(", ", s.extraArchiveExtensions),
                                (s, v) -> s.extraArchiveExtensions = endings(v))).alsoFoundBy("extension")
                .note("These always do: " + builtIn + ". Every other file opens on its own: Java sources, logs, XML, pictures.")
                .section("Folders")
                .row("Folder levels to index", "Below an opened folder. Deeper files are still in the project tree." + NEXT_OPEN,
                        bind.number("Folder levels to index", 1, 256, 1, "levels", s -> s.directoryDepth, (s, v) -> s.directoryDepth = v)).alsoFoundBy("depth directory");
    }

    static List<String> endings(String text) {
        Set<String> all = new java.util.LinkedHashSet<>();
        for (String x : text.split("[,;\\s]+")) {
            String v = x.strip().replaceFirst("^[*.]+", "").toLowerCase(Locale.ROOT);
            if (!v.isEmpty()) {
                all.add(v);
            }
        }
        return new ArrayList<>(all);
    }

    private static String wrongEnding(List<String> all) {
        return all.stream().filter(x -> !x.matches("[a-z0-9][a-z0-9_.-]*")).findFirst().map(x -> "\"" + x + "\" can't be the ending of a file name").orElse(null);
    }

    // ------------------------------------------------------------------ original sources

    private Form sources() {
        TextArea filters = Fields.area("Packages to look up", bind.settings().mavenFilters, 4);
        bind.complete(filters, Pages::wrongFilter, s -> s.mavenFilters, (s, v) -> s.mavenFilters = v.strip().replaceAll("\\s+", " "));
        Button defaults = Buttons.normal("Default Packages", () -> workbench.services().preferences().change(s -> s.mavenFilters = new Settings().mavenFilters));
        Runnable state = () -> Availability.set(defaults, new Settings().mavenFilters.equals(bind.settings().mavenFilters) ? "These are the default packages" : null);
        state.run();
        bind.onRefresh(state);
        Path folder = lens.home().sourcesDir();
        return new Form()
                .section("Download")
                .row("Download original sources", "Classes of libraries then offer their original source. Nothing is sent while this is off.",
                        bind.onOff("Download original sources", s -> s.mavenSources, (s, v) -> s.mavenSources = v)).alsoFoundBy("maven network internet")
                .note("Only the Maven name of a library, or the SHA-1 number of its JAR, is sent to the addresses below.")
                .row("Repository", "Where the source JARs are, for example your company's Nexus or Artifactory.",
                        bind.text("Repository", new Settings().mavenRepository, Pages::wrongAddress, s -> s.mavenRepository,
                                (s, v) -> s.mavenRepository = v.isBlank() ? new Settings().mavenRepository : v.strip())).alsoFoundBy("maven url")
                .row("Search by SHA-1", "Finds the name of a JAR that doesn't say it.",
                        bind.text("Search by SHA-1", new Settings().mavenSearch, Pages::wrongAddress, s -> s.mavenSearch,
                                (s, v) -> s.mavenSearch = v.isBlank() ? new Settings().mavenSearch : v.strip())).alsoFoundBy("maven url")
                .section("Packages")
                .wide("packages filter include exclude privacy", filters)
                .note("+ looks up a package and all below it, - never does. The longest one that fits decides, and packages without one are never looked up. "
                        + "The default leaves out com, except for well-known open-source packages, so your own code stays private.")
                .row("Default packages", "The list JavaLens came with.", defaults)
                .section("Downloads")
                .row("Downloaded sources", folder.toString(), Buttons.normal("Show in Explorer", "folder", () -> showFolder(workbench, folder)));
    }

    private static String wrongAddress(String text) {
        try {
            URI u = URI.create(text.strip());
            return text.isBlank() || u.getHost() != null && ("https".equals(u.getScheme()) || "http".equals(u.getScheme())) ? null : "Type an address that starts with https://";
        } catch (IllegalArgumentException e) {
            return "This is no address";
        }
    }

    private static String wrongFilter(String text) {
        for (String x : text.strip().split("\\s+")) {
            if (!x.isEmpty() && !x.matches("[+-][A-Za-z_$][\\w$.]*")) {
                return "\"" + x + "\" needs a + or - in front, for example +org.apache";
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ plugins

    private Form plugins() {
        Path folder = lens.home().pluginsDir();
        Form f = new Form().section("Installed");
        List<Plugin> all = lens.plugins().plugins();
        for (Plugin p : all) {
            String name = p.manifest() == null ? p.jar().getFileName().toString() : p.manifest().name() + " " + p.manifest().version();
            f.row(name, p.loaded() ? p.jar().toString() : p.problem(), p.loaded() ? Chips.chip("Loaded", Tone.SUCCESS) : Chips.chip("Not loaded", Tone.DANGER));
        }
        return f.row("Plugin folder", (all.isEmpty() ? "No plugin is installed. " : "") + "Put plugin JARs into " + folder + " and start JavaLens again.",
                Buttons.normal("Show in Explorer", "folder", () -> showFolder(workbench, folder))).alsoFoundBy("extension install");
    }
}
