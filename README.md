# JavaLens

A desktop Java decompiler with an IDE-style interface: open any JAR, WAR, EAR, AAR, JMOD, KAR, ZIP, class file or folder (nested archives included), find any symbol as you type, follow cross-references, and read the source from Vineflower, CFR or the raw bytecode.

The design is in [docs/JavaLens — Next-Gen Java Decompiler Architecture & Build Plan.md](docs/JavaLens%20—%20Next-Gen%20Java%20Decompiler%20Architecture%20&%20Build%20Plan.md).

## Build and run

Requirements: any JDK 11+ to start Gradle. The build compiles for **Java 21**; if no JDK 21 is installed, Gradle downloads one automatically (foojay toolchain resolver).

```bash
./gradlew build                                   # compile everything, run all tests
./gradlew :javalens-ui-fx:run --args=app.ear      # desktop app (optionally with files to open)
./gradlew :javalens-cli:installDist               # CLI in javalens-cli/build/install/javalens
./gradlew :javalens-testkit:run --args=build/samples   # sample order-service.ear and Boot jar
```

Installed start scripts use `JAVA_HOME`; point it at a JDK 21.

### Packaging: runnable jar and Windows .exe

```bash
./gradlew :javalens-ui-fx:fatJar        # javalens-ui-fx/build/dist/javalens-0.1.0.jar  (java -jar, needs Java 21)
./gradlew :javalens-ui-fx:appImageZip   # javalens-ui-fx/build/dist/JavaLens-0.1.0-windows-x64.zip
./gradlew :javalens-ui-fx:installer     # JavaLens-0.1.0.exe installer (needs WiX Toolset 3.x on PATH)
```

- **Runnable jar** (19 MB): `java -jar javalens-0.1.0.jar [files…]` starts the desktop app; `java -cp javalens-0.1.0.jar com.javalens.cli.JavaLensCli …` runs the CLI. It carries the JavaFX libraries of the system it was built on and unpacks them to `~/.javalens/javafx`.
- **App image** (73 MB zip, about 175 MB unpacked): unzip anywhere and double-click `JavaLens\JavaLens.exe`. It bundles its own Java runtime, so no Java install is needed, and unpacks nothing. `javalens-cli.exe` in the same folder is the command line.
- **Installer**: `installer` wraps the app image into a setup `.exe` with Start-menu entry and desktop shortcut (`-PinstallerType=msi` for an MSI). jpackage on JDK 21 needs [WiX Toolset 3.x](https://github.com/wixtoolset/wix3/releases) installed; the app image needs nothing extra.
- Packages are built for the OS they are built on: run the same tasks on macOS or Linux for those platforms.

### CLI

```bash
javalens index    app.ear                                  # index and print statistics
javalens search   app.ear plcOrd                           # CamelCase, prefix, substring
javalens search   app.ear 'ann:@Transactional'             # also m: c: f: str: num: res: ref: in: /regex/ get*Id
javalens usages   app.ear com.acme.order.service.OrderService#placeOrder
javalens trace    app.ear com.acme.order.service.OrderService#placeOrder  # every way that leads there, and what it calls next
javalens decompile app.ear com.acme.order.service.OrderService -e cfr
javalens export   app.ear -o out.zip --layout GRADLE       # SOURCES_ONLY, MAVEN, GRADLE
javalens engines
javalens links    app.ear com.acme.order.service.OrderService  # where Ctrl+Click on each identifier goes
javalens memory   app.ear [--histogram]                    # open like the app, then report heap and disk use
```

## Modules

| Module | Contents |
|---|---|
| `javalens-api` | SPI and models: `Archive`, `Entry`, `ByteSource`, `ArchiveHandler`, `DecompilerEngine`, `LineMap` |
| `javalens-vfs` | Archive VFS: own ZIP central-directory reader (ZIP64, prepended data), nested archives read in place (STORED slices; DEFLATED ones of 256 KB or more extracted once to the disk cache, smaller ones inflated in memory), detection by content, zip-bomb limits, folders, single class files, `jrt:/` |
| `javalens-index` | One-pass ASM indexer (declarations + code references), columnar symbol table with sorted string pool, trigram bitmaps, reference table, type graph, call graph that is searched backwards for call traces; compact segment files (front-coded strings, bit-packed columns, Roaring bitmaps) cached by content hash and read memory-mapped; query engine with ranking |
| `javalens-decompiler` | Engine registry, time budget and fallback chain, memory + disk decompile cache; engines `engine-vineflower`, `engine-cfr`, `engine-bytecode` (ASM Textifier + frame inspector) |
| `javalens-core` | Application services: workspace, background scheduler, source service, symbol resolver (hyperlinks), usages with snippets, export, stack traces, instruction search, recompile check, plugins, cache cleanup, memory report |
| `javalens-ui-common` | What a desktop UI needs without a toolkit: commands, shortcuts, layout, session, tasks, messages, search, hierarchy and call trace models, Java lexer, colours, icons |
| `javalens-ui-fx` | The desktop app: JavaFX 21 + AtlantaFX, own code view, Inter and JetBrains Mono; also the packages |
| `javalens-ui-swing` | The first desktop app (Swing + FlatLaf, RSyntaxTextArea) |
| `javalens-cli` | picocli front end |
| `javalens-testkit` | Builds realistic sample archives (EAR → WAR → stored JARs, Spring Boot jar) for tests and demos |
| `bench` | Speed gate and synthetic corpus generator |

## Desktop app

`javalens-ui-fx` is laid out like a modern code editor: one title bar with the menus, the search box in its middle and buttons for the panels (as in VS Code), the project tree on the left, editor tabs in the middle, Structure and Hierarchy on the right, and one panel below for Search, Call Trace, Stack Traces and Log. Panels can be hidden, resized and moved to another side; **File › Reopen Last Session** brings back archives, tabs and positions.

- **Search:** one place for types, members, strings, code, references, files and bytecode. The chips above the results choose the kind; the scope and "Include libraries" count for all of them. Results are a tree with a code preview beside it. Usages and the Security Scan (13 rules) open as tabs there, can be pinned, and the last searches are kept. **Shift Shift** opens the same search as a small box, which also takes `>` for commands, `:` for a line, and the prefixes `m: c: f: str: num: res: ref: ann: insn: in:`.
- **Reading:** folding (imports fold on open), indent guides, matching brackets, sticky class and method lines, a minimap, marks in the scrollbar, original and decompiled line numbers, and **Align to Original Lines**. **Zen Mode** leaves only the code on the screen.
- **Understanding:** a card with signature, archive and usage count when the mouse rests on a name; "N usages" above each method, which opens the list in place; type hierarchy, callers and callees; the original source where it can be found.
- **Call Trace:** for a class, a method or a field, every way that leads there from where the program starts, and what it calls next. At the left are the starting points, by kind: web requests, `main` methods, EJBs, messages and timers, classes named in configuration files, methods that Java or a framework calls, static initialisers, and methods without a caller. At the right is the shortest way from the selected one, with the line of each call; "+2 ways" unfolds the others. It follows interfaces, lambdas and objects that a thread or framework runs later. It reads the code and doesn't run it: it shows the ways that are possible, and calls by reflection can't be seen. **Copy as Stack Trace** gives a way as text.
- **Engines:** Vineflower, CFR and bytecode, chosen per class above its code. **Compare Engines** puts up to three side by side, with differences marked and a check whether the result compiles again. A class that needs more than the time limit offers "Give it more time".
- **Tabs:** a single click in the tree shows a class in a preview tab, a double-click keeps it. Pin, split, drag, Ctrl+Tab, reopen.
- **Export:** one class, a folder or a whole archive, as sources, Maven or Gradle project, into a folder or a ZIP.
- **Settings** are a tab with a search over all pages. Every shortcut can be changed, on top of the presets IntelliJ IDEA, Eclipse and JD-GUI.

Three themes: **Light** (the default), **Dark** (pure black, for OLED and low light) and **High contrast**, built from one set of colour tokens (`ThemePalette` in `javalens-ui-common`); `ThemePaletteTest` keeps every text and highlight pair readable (WCAG ratios). Screens are built only from the components in `com.javalens.fx.components`; `./gradlew :javalens-ui-fx:gallery` shows each of them in every state, and `DesignRulesTest` fails when a screen goes around them. Icons are [Lucide](https://lucide.dev) (ISC licence, see `icons/LICENSE-lucide.txt`). The app icon is two SVG masters (`icon.svg`, and `icon-small.svg` with thicker strokes), and versions of the small one fitted to whole pixels for the common sizes up to 42 px, in `javalens-ui-common/src/main/resources/com/javalens/ui/branding/`; run `./gradlew :javalens-ui-swing:brandingPictures` after changing them, which draws the bitmaps and `JavaLens.ico` that are kept with the sources.

| Action | IntelliJ keymap (default) |
|---|---|
| Quick search | Shift Shift |
| Go to class / symbol / file | Ctrl+N / Ctrl+Alt+Shift+N / Ctrl+Shift+N |
| Search in code / references / strings, Security Scan | Ctrl+Shift+F / Ctrl+Shift+S / Alt+3, Alt+4 |
| Go to declaration | Ctrl+B or Ctrl+Click (on a variable or field: its class; on a call: the method, following chained calls) |
| Go to implementation | Ctrl+Alt+B (implementing methods, or sub-classes of a type) |
| Find usages / show them in place | Alt+F7 / Ctrl+Alt+F7 (or click an "N usages" hint) |
| Type hierarchy / callers / callees | Ctrl+H / Ctrl+Alt+H / Ctrl+Alt+Shift+H |
| Call trace: every way that leads here, and what comes next | Ctrl+Shift+H |
| File structure, go to line, recent files | Ctrl+F12, Ctrl+G, Ctrl+E |
| Find in the editor, next / previous match | Ctrl+F, F3 / Shift+F3 |
| Source / bytecode / hex | Ctrl+1 / Ctrl+2 / Ctrl+3 |
| Switch engine, compare engines | Alt+E, Ctrl+Alt+D |
| Original source, align to original lines | Ctrl+Alt+J, Ctrl+Alt+L |
| Quick info, copy reference | Ctrl+Q, Ctrl+Alt+Shift+C |
| Split right, reopen closed tab, next tab | Ctrl+\, Ctrl+Shift+T, Ctrl+Tab |
| Zoom in / out / reset, Zen Mode | Ctrl+= / Ctrl+- / Ctrl+0, Ctrl+Alt+Z |
| Back / forward | Ctrl+Alt+Left / Right |
| Bookmark, paste stack trace, settings | F11, Ctrl+Shift+V, Ctrl+Alt+S |
| Panels | Alt+1 Project, Alt+2 Bookmarks, Alt+7 Structure, Alt+0 Log |

**Help › Keyboard Shortcuts** lists all of them and changes them.

The Project tree has two views (in the menu of its header): **Folders**, the default, is JD-GUI's layout, with the real folder structure, compacted packages such as `com.ofss.pmts`, and every `.class` file including inner classes. **Packages** groups class roots into flat packages and library folders into "N JARs".

### The first desktop app (Swing)

`./gradlew :javalens-ui-swing:run --args=app.ear` still starts the first UI. It shares the engine, the settings and the caches with the new one, and both can be open at the same time. It is no longer packaged.

Large archives index in batches: search works on each finished batch, and the status bar shows the progress, with Stop, until all of it is done. The packaged app may use up to half the machine's RAM.

Settings and `plugins/` live in `~/.javalens` (override with `-Djavalens.home=…`); caches live in `~/.javalens/cache` (see Memory and storage). **Tools › Memory Report** shows where memory and disk go.

**Plugins:** a jar in `~/.javalens/plugins` with `META-INF/javalens-plugin.properties` (`id`, `name`, `version`, `apiVersion=1`) contributes `DecompilerEngine` or `ArchiveHandler` implementations through `META-INF/services`.

## Memory and storage

Opening an archive keeps almost nothing on the Java heap; the bulk lives in files under the cache folder, which the OS pages in and out as needed:

| Folder | Contents |
|---|---|
| `cache/index` | One immutable segment file per archive, keyed by content hash and memory-mapped: a front-coded string pool, bit-packed columns (with dictionary, back-reference and run-length encodings), trigram bitmaps over distinct names, references sorted by source |
| `cache/nested` | Compressed nested archives (a WAR's `WEB-INF/lib` jars inside an EAR) extracted once, so they are read from disk rather than held in memory |
| `cache/decompiled` | Decompiled sources; only the last 16 M chars stay in memory |

**Settings › Storage** moves the cache folder (takes effect after a restart), sets the size limit (2 GB by default; least recently used files are removed first, never files used in the current session) and clears the caches. Cache files of older JavaLens versions are removed automatically. The JVM is started with G1 periodic collections and tight free-heap ratios, so an idle app hands unused memory back to the OS.

Measured with `javalens memory` on a 300 MB production EAR (153 nested archives, 86,524 classes, 5.5 M symbols, 12.1 M references), 4 Dec 2026:

| | Before | Now |
|---|---|---|
| Live heap after indexing | 1,303 MB | 47 MB |
| Heap committed | 2.9–4.4 GB | 76 MB |
| Index on disk | 819 MB | 324 MB |
| First index / reopen from cache | 32.6 s / 6.8 s | 22–26 s / 1.5 s |

## Speed gate (Phase 1)

```bash
./gradlew :bench:speedGate                                   # synthetic 50,000-class jar
powershell -File bench/corpus/fetch.ps1                      # or: sh bench/corpus/fetch.sh
./gradlew :bench:speedGate -Pcorpus=bench/corpus/data        # real libraries from Maven Central
```

`-Pcorpus` also takes a single archive (for example an EAR). Results on an 8-core Windows laptop, 4 Dec 2026 (timings vary with machine load):

| Target | Goal | Synthetic 50k classes | 300 MB EAR (86k classes, 153 archives) |
|---|---|---|---|
| File tree visible | < 1 s | 261 ms | 36 ms |
| First full index, scaled to 50k classes | < 15 s | 9.9 s | 12.5–15.2 s |
| Reopen (cached) | < 1 s | 109 ms | 1.1 s |
| Keystroke to results, p95 | < 50 ms | 15.2 ms | 43.0 ms |
| Find usages, p95 | < 200 ms | 167 ms | 7.4 ms |
| Call trace: read ahead once (28 Dec) | < 2 s | 0.2–0.3 s | 1.0–1.3 s |
| Call trace, p95 (28 Dec) | < 2 s | 1.1–2.6 s | 80–90 ms |
| Call trace, the slowest (28 Dec) | < 10 s | 5.0–8.1 s | 2.3–2.5 s |
| Index heap per symbol | < 4 B | 0.2 B | 1.8 B |
| Index on disk per symbol or reference | < 24 B | 14.5 B | 18.4 B |

In the synthetic archive nearly every method leads to every other one, so each of its call traces visits all 400,000 methods; the slowest is the first, which reads all callers once.

The other EAR values are older than the word index. On 28 Dec, with 9.4 M instead of 5.5 M symbols, three runs gave 74–97 s for the first index (scaled), 13 s for reopening, 87–161 ms per keystroke and 21–39 ms for find usages. Of the 13 s, 11 s are Windows opening one unpacked WAR with 395,000 entries; every program waits that long for this file.

Each run deletes the caches of earlier runs under `bench/build/speed-gate`.

## Not in this build

Deferred from the plan: Procyon engine, archive diff, rename/comments/mapping files, scripting, Kotlin awareness, and all v2.0 items (editing, Android, live JVM, debugging). JD-Core is excluded (GPLv3).

`-Djavalens.demo="waitIndex;command:gotoClass;type:OrderService;press:Enter;waitText;shot:out.png;exit"` drives the app for smoke checks and screenshots; the steps are in `com.javalens.fx.dev.DemoScript`. `-Djavalens.newInstance=true` keeps it apart from a window that is open.
