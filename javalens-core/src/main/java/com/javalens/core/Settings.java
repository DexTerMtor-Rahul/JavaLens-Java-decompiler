package com.javalens.core;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** User settings, stored as JSON in {@code ~/.javalens/settings.json}. */
public final class Settings {
    public String theme = "light";
    public String engine = "vineflower";
    public String keymap = "intellij";
    /** Keys the user has changed, on top of the keymap: command id → its keys. No keys means that it has none any more. */
    public Map<String, List<String>> ownKeys = new LinkedHashMap<>();
    /** Letters are smoothed with shades of one colour. Off: with Windows' ClearType, which looks sharper and harder. */
    public boolean softText = true;
    /** Lower rows and controls, so more fits on the screen. */
    public boolean compactRows;
    public int editorFontSize = 13;
    public boolean includeLibrariesInSearch = true;
    public boolean showJdkRuntime = true;
    /** Project tree layout: "folders" (JD-GUI style) or "packages". */
    public String projectView = "folders";
    /** Expand the Project tree to the file of the selected editor tab. */
    public boolean selectOpenedFile = true;
    /** Structure panel: members by name instead of as in the source, and with or without fields. */
    public boolean structureByName = false;
    public boolean structureFields = true;
    public boolean prewarmNeighbours = true;
    // ---- editor
    /** Fold arrows in the gutter for members, imports and comment blocks. */
    public boolean codeFolding = true;
    /** Collapse the import block when a class opens. */
    public boolean foldImports = true;
    public boolean indentGuides = true;
    /** Highlight both brackets of the pair at the caret. */
    public boolean bracketPairs = true;
    /** Pin the enclosing class and method declarations at the top while scrolling. */
    public boolean stickyScroll = true;
    public int stickyMaxLines = 3;
    /** Off by default: at a small size it shows shape, not code, and crowds the editor's right edge. */
    public boolean showMinimap = false;
    /** Gutter line numbers: "decompiled", "original" (the class file's lines, as in stack traces) or "both". */
    public String lineNumbers = "both";
    /** Download original sources of libraries from a Maven repository (off: no network access). */
    public boolean mavenSources;
    /** Repository holding {@code -sources.jar} files; point it at an internal mirror if Maven Central is blocked. */
    public String mavenRepository = "https://repo1.maven.org/maven2";
    /** Search service used to identify a jar without pom.properties by its SHA-1. */
    public String mavenSearch = "https://search.maven.org/solrsearch/select";
    /** JD-GUI style package filters: the longest matching prefix decides; others are never looked up. */
    public String mavenFilters = "+org +com.google +com.fasterxml +com.sun +com.ibm.icu +com.zaxxer +com.h2database -com "
            + "+io +net +javax +jakarta +junit +ch.qos +lombok +reactor +kotlin +groovy +antlr +edu +joptsimple";
    /** Saved sources: prefix lines with {@code /* 42 *}{@code /}, their original line number. */
    public boolean saveOriginalLineNumbers;
    /** Saved sources: start with a comment naming the archive, entry, Java version and engine. */
    public boolean saveMetadataHeader = true;
    /** Engines whose output is padded so code sits on its original line numbers (JD-GUI's "realign"). */
    public List<String> realignEngines = new ArrayList<>();
    /** Quick-info card when the mouse rests on a symbol. */
    public boolean hoverInfo = true;
    public int hoverDelayMs = 600;
    /** Remembered find-bar toggles. */
    public boolean findMatchCase;
    public boolean findWholeWord;
    public boolean findRegex;
    /** Remembered Search (JD-GUI style) choices: kinds as names of ConstantPoolSearch.Kind. */
    public List<String> poolKinds = new ArrayList<>(List.of("TYPE", "METHOD"));
    public boolean poolDeclarations = true;
    public boolean poolReferences = true;
    /** The search station remembers what was looked for. */
    public boolean keepSearchHistory = true;
    /** The last searches of the search station, newest first. */
    public List<PastSearch> searchHistory = new ArrayList<>();
    /** The kind of result the search station looks for, as it was left. */
    public String searchKind = "ALL";
    /** The code beside the results of the search station. */
    public boolean searchPreview = true;
    public long decompileBudgetMillis = 5000;
    /** Cache root (index, extracted nested jars, decompiled sources); empty means ~/.javalens/cache. */
    public String cacheDir = "";
    /** Size limit for all caches together; least recently used files are removed first. */
    public int cacheLimitMb = 2048;
    public List<String> recentFiles = new ArrayList<>();
    /** File extensions, besides the built-in ones, whose entries open as nested archives (e.g. "bar"). */
    public List<String> extraArchiveExtensions = new ArrayList<>();
    /** Folder levels scanned below an opened directory. */
    public int directoryDepth = 15;
    /** Wrap editor tabs onto several rows instead of one scrolling row. */
    public boolean wrapTabs = false;
    public Map<String, Integer> layout = new LinkedHashMap<>();
    public Map<String, Map<String, String>> engineOptions = new LinkedHashMap<>();

    /** One search that can be done again. */
    public static final class PastSearch {
        public String text;
        public String kind;
        public boolean matchCase;
        public boolean wholeWord;
        public boolean regex;
        public boolean anyWord;
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final int MAX_RECENT = 15;

    public static Settings load(Path file) {
        try {
            if (Files.isRegularFile(file)) {
                Settings s = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), Settings.class);
                if (s != null) {
                    if (s.recentFiles == null) {
                        s.recentFiles = new ArrayList<>();
                    }
                    if (s.layout == null) {
                        s.layout = new LinkedHashMap<>();
                    }
                    if (s.engineOptions == null) {
                        s.engineOptions = new LinkedHashMap<>();
                    }
                    if (s.mavenFilters == null) {
                        s.mavenFilters = new Settings().mavenFilters;
                    }
                    if (s.mavenRepository == null || s.mavenRepository.isBlank()) {
                        s.mavenRepository = new Settings().mavenRepository;
                    }
                    if (s.mavenSearch == null || s.mavenSearch.isBlank()) {
                        s.mavenSearch = new Settings().mavenSearch;
                    }
                    if (s.realignEngines == null) {
                        s.realignEngines = new ArrayList<>();
                    }
                    if (s.lineNumbers == null) {
                        s.lineNumbers = "both";
                    }
                    if (s.extraArchiveExtensions == null) {
                        s.extraArchiveExtensions = new ArrayList<>();
                    }
                    if (s.searchHistory == null) {
                        s.searchHistory = new ArrayList<>();
                    }
                    if (s.ownKeys == null) {
                        s.ownKeys = new LinkedHashMap<>();
                    }
                    return s;
                }
            }
        } catch (IOException | RuntimeException e) {
            // unreadable settings: start from defaults
        }
        return new Settings();
    }

    public synchronized void save(Path file) {
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, GSON.toJson(this), StandardCharsets.UTF_8);
        } catch (IOException e) {
            // settings are best effort
        }
    }

    public synchronized void addRecent(Path p) {
        String s = p.toAbsolutePath().toString();
        recentFiles.remove(s);
        recentFiles.add(0, s);
        while (recentFiles.size() > MAX_RECENT) {
            recentFiles.remove(recentFiles.size() - 1);
        }
    }

    public Map<String, String> optionsFor(String engineId) {
        return engineOptions.getOrDefault(engineId, Map.of());
    }
}
