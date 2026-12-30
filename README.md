<div align="center">

<img src="docs/images/logo.png" alt="JavaLens logo" width="112" height="112">

# JavaLens

**Look inside any Java archive in seconds.**<br>
A fast desktop Java decompiler and archive browser with an IDE-style interface.

<p>
  <img alt="Java 21" src="https://img.shields.io/badge/Java-21-ED8B00?logo=openjdk&logoColor=white">
  <img alt="JavaFX 21" src="https://img.shields.io/badge/JavaFX-21-2C6EBF">
  <img alt="Gradle" src="https://img.shields.io/badge/build-Gradle-02303A?logo=gradle&logoColor=white">
  <img alt="Engines" src="https://img.shields.io/badge/engines-Vineflower%20%C2%B7%20CFR%20%C2%B7%20Bytecode-6E56CF">
  <img alt="Windows x64" src="https://img.shields.io/badge/package-Windows%20x64-0078D4?logo=windows&logoColor=white">
</p>

<p>
  <a href="#-highlights">Highlights</a> ·
  <a href="#-a-closer-look">Tour</a> ·
  <a href="#-getting-started">Getting started</a> ·
  <a href="#-command-line">CLI</a> ·
  <a href="#-performance">Performance</a> ·
  <a href="#-architecture">Architecture</a> ·
  <a href="#-roadmap">Roadmap</a>
</p>

</div>

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/images/hero-dark.png">
  <img alt="JavaLens showing an EAR in the Project tree, OrderService decompiled by Vineflower, and its Structure panel" src="docs/images/hero-light.png">
</picture>

Open a **JAR, WAR, EAR, AAR, JMOD, KAR, ZIP, `.class` file or folder** (archives inside archives too). Find any symbol as you type, follow every cross-reference, trace how a method can be reached, and read the code as Vineflower, CFR or raw bytecode gives it, all without unpacking anything.

---

## ✨ Highlights

| | |
|---|---|
| ⚡ **Built for big archives** | A 300 MB EAR with 86k classes and 153 nested archives indexes in the background and reopens from cache in about 1.5 s, using **47 MB** of live heap. |
| 🔎 **One search for everything** | Types, members, strings, code, references, files and bytecode. CamelCase (`plcOrd` → `placeOrder`), prefixes and regex. Press **Shift Shift** from anywhere. |
| 🧭 **Call Trace** | For a method, class or field: every way that leads to it from where the program starts (web requests, `main`, EJBs, timers, config files), and what it calls next. |
| ⚖️ **Three engines, side by side** | Vineflower, CFR and bytecode, chosen per class. **Compare Engines** puts up to three next to each other, marks the differences and checks whether each result compiles again. |
| 🧩 **Reads like an IDE** | Ctrl+Click navigation, "N usages" above each method, hover cards, type hierarchy, callers and callees, folding, sticky lines, original line numbers. |
| 📝 **Markdown and Mermaid preview** | `.md` files open in a rendered preview with Mermaid diagrams drawn offline. Text and Hex are one click away. |
| 📂 **Open anything, straight away** | Drop an archive to browse it as a project, or drop a single `.class`, `.java`, `.md` or text file to open it directly in a tab. |
| 🎨 **Light, Dark and High contrast** | Built from one set of colour tokens, with a test that checks every text colour against WCAG contrast ratios. |

---

## 🖼️ A closer look

### Search everything as you type

**Shift Shift** opens one box over types, members, strings and files. It also accepts `>` for commands, `:` for a line, and filters such as `m:`, `c:`, `f:`, `str:`, `num:`, `res:`, `ref:`, `ann:`, `insn:` and `in:`. The full **Search** panel adds code and reference search, a results tree with a code preview, and a 13-rule **Security Scan**.

<img alt="Shift Shift search for plcOrd finding PlaceOrderCommand, placeOrder methods, a string and a properties entry" src="docs/images/search.png">

### Call Trace: how does the program get here?

Press **Ctrl+Shift+H** on a method. On the left are the starting points, grouped by kind: web requests, `main` methods, EJBs, messages and timers, classes named in configuration files, and methods that Java or a framework calls. On the right is the shortest way from the selected one, with the line of each call, followed by what it calls next. The trace follows interfaces, lambdas and work handed to threads or frameworks. **Copy as Stack Trace** gives you a way as text.

<img alt="Call Trace for OrderService.placeOrder with three starting points: an EJB, a web.xml controller and a batch job" src="docs/images/calltrace.png">

> Call Trace reads the code and does not run it. It shows the ways that are possible; calls made by reflection cannot be seen.

### Compare decompilers

When one engine gets a class wrong, check another. **Compare Engines** (Ctrl+Alt+D) lines up the engines by original source line, marks where they differ, and shows whether each result recompiles. A class that needs more than the time limit offers **Give it more time**.

<img alt="Compare Engines with Vineflower and CFR side by side, aligned to original line numbers, both marked Recompiles" src="docs/images/compare.png">

### Markdown with Mermaid diagrams

Open a `.md` file and it shows rendered, with fenced `mermaid` blocks drawn as diagrams. The renderer is bundled, so it works offline. Raw HTML is escaped and unsafe links are removed. The preview follows the app theme.

<img alt="Markdown preview of the JavaLens module overview with a Mermaid flowchart, in the Dark theme" src="docs/images/markdown-mermaid.png">

### And more

- **Reading:** imports fold on open, plus indent guides, matching brackets, sticky class and method lines, scrollbar marks, original and decompiled line numbers, **Align to Original Lines**, and **Zen Mode**. A minimap can be turned on in Settings.
- **Understanding:** hover cards with signature, archive and usage count; usages shown in place; Go to Implementation; the original source where it can be found.
- **Tabs:** a single click previews, a double-click keeps the tab. Pin, split, drag, Ctrl+Tab, and reopen closed tabs. **File › Reopen Last Session** brings back archives, tabs and positions.
- **Export:** one class, a folder or a whole archive, as plain sources or as a Maven or Gradle project, into a folder or a ZIP.
- **Settings and keymaps:** a searchable Settings tab. Every shortcut can be changed, starting from the IntelliJ IDEA, Eclipse or JD-GUI preset.
- **Project tree:** a **Folders** view (JD-GUI style: real folders, compacted packages, every `.class` including inner classes) or a **Packages** view.
- **Plugins:** add your own `DecompilerEngine` or `ArchiveHandler` as a jar in `~/.javalens/plugins`.

---

## 🚀 Getting started

### Requirements

Any **JDK 11+** can start Gradle. The build compiles for **Java 21**; if no JDK 21 is installed, Gradle downloads one automatically through the foojay toolchain resolver.

### Build and run

```bash
git clone https://github.com/DexTerMtor-Rahul/JavaLens-Java-decompiler.git
cd JavaLens-Java-decompiler

./gradlew build                                        # compile everything, run all tests
./gradlew :javalens-ui-fx:run --args=app.ear           # start the desktop app (files to open are optional)
./gradlew :javalens-testkit:run --args=build/samples   # build sample archives to try it on
```

On Windows, use `gradlew.bat`. The sample task writes a realistic `order-service.ear` (EAR → WAR → JARs) and a Spring Boot jar, which is what the screenshots above show.

### Package it

```bash
./gradlew :javalens-ui-fx:fatJar        # build/dist/javalens-0.1.0.jar
./gradlew :javalens-ui-fx:appImageZip   # build/dist/JavaLens-0.1.0-windows-x64.zip
./gradlew :javalens-ui-fx:installer     # JavaLens-0.1.0.exe setup (needs WiX Toolset 3.x)
```

| Package | Size | How to use it |
|---|---|---|
| **Runnable jar** | ~60 MB | `java -jar javalens-0.1.0.jar [files…]`. Needs Java 21. It unpacks its JavaFX libraries to `~/.javalens/javafx`. |
| **App image** | ~154 MB zip | Unzip anywhere and run `JavaLens\JavaLens.exe`. It bundles its own Java runtime, so nothing else is needed. `javalens-cli.exe` is next to it. |
| **Installer** | | Wraps the app image in a setup `.exe` with a Start menu entry and a desktop shortcut (`-PinstallerType=msi` for an MSI). Needs [WiX Toolset 3.x](https://github.com/wixtoolset/wix3/releases) on `PATH`. |

Packages are built for the OS they are built on: run the same tasks on macOS or Linux to get packages for those systems.

---

## 💻 Command line

Everything the app indexes is also available from a terminal:

```bash
./gradlew :javalens-cli:installDist      # → javalens-cli/build/install/javalens
```

```bash
javalens index     app.ear                                   # index and print statistics
javalens search    app.ear plcOrd                            # CamelCase, prefix, substring
javalens search    app.ear 'ann:@Transactional'              # also m: c: f: str: num: res: ref: in: /regex/ get*Id
javalens usages    app.ear com.acme.order.service.OrderService#placeOrder
javalens trace     app.ear com.acme.order.service.OrderService#placeOrder
javalens decompile app.ear com.acme.order.service.OrderService -e cfr
javalens export    app.ear -o out.zip --layout GRADLE        # SOURCES_ONLY, MAVEN, GRADLE
javalens links     app.ear com.acme.order.service.OrderService   # where Ctrl+Click on each name goes
javalens memory    app.ear [--histogram]                     # heap and disk use, measured like the app
javalens engines
```

The runnable jar includes the CLI too: `java -cp javalens-0.1.0.jar com.javalens.cli.JavaLensCli …`

---

## ⌨️ Keyboard shortcuts

The default keymap follows IntelliJ IDEA. **Help › Keyboard Shortcuts** lists every shortcut and lets you change it.

| Action | Shortcut |
|---|---|
| Quick search | **Shift Shift** |
| Go to class / symbol / file | Ctrl+N / Ctrl+Alt+Shift+N / Ctrl+Shift+N |
| Go to declaration / implementation | Ctrl+B or Ctrl+Click / Ctrl+Alt+B |
| Find usages / show them in place | Alt+F7 / Ctrl+Alt+F7 |
| **Call Trace** | **Ctrl+Shift+H** |
| Source / bytecode / hex | Ctrl+1 / Ctrl+2 / Ctrl+3 |
| Switch engine / compare engines | Alt+E / Ctrl+Alt+D |

<details>
<summary><b>All shortcuts</b></summary>

| Action | Shortcut |
|---|---|
| Search in code / references / strings, Security Scan | Ctrl+Shift+F / Ctrl+Shift+S / Alt+3, Alt+4 |
| Type hierarchy / callers / callees | Ctrl+H / Ctrl+Alt+H / Ctrl+Alt+Shift+H |
| File structure, go to line, recent files | Ctrl+F12, Ctrl+G, Ctrl+E |
| Find in the editor, next / previous match | Ctrl+F, F3 / Shift+F3 |
| Original source, align to original lines | Ctrl+Alt+J, Ctrl+Alt+L |
| Quick info, copy reference | Ctrl+Q, Ctrl+Alt+Shift+C |
| Split right, reopen closed tab, next tab | Ctrl+\\, Ctrl+Shift+T, Ctrl+Tab |
| Zoom in / out / reset, Zen Mode | Ctrl+= / Ctrl+- / Ctrl+0, Ctrl+Alt+Z |
| Back / forward | Ctrl+Alt+Left / Right |
| Bookmark, paste stack trace, settings | F11, Ctrl+Shift+V, Ctrl+Alt+S |
| Panels | Alt+1 Project, Alt+2 Bookmarks, Alt+7 Structure, Alt+0 Log |

</details>

---

## 📊 Performance

Measured on an 8-core Windows laptop against a goal for each step, using a synthetic 50,000-class jar and a 300 MB production EAR (86k classes, 153 nested archives), 4 Dec 2026:

| Step | Goal | Synthetic, 50k classes | 300 MB EAR |
|---|---|---|---|
| File tree visible | < 1 s | 261 ms | **36 ms** |
| Reopen (cached) | < 1 s | 109 ms | 1.1 s |
| Keystroke to results, p95 | < 50 ms | 15.2 ms | 43.0 ms |
| Find usages, p95 | < 200 ms | 167 ms | **7.4 ms** |
| Call trace, p95 (28 Dec) | < 2 s | 1.1–2.6 s | 80–90 ms |
| Index heap per symbol | < 4 B | 0.2 B | 1.8 B |

Opening an archive keeps almost nothing on the Java heap. The index is a compact, memory-mapped file on disk, so the OS pages it in only as needed:

| Same 300 MB EAR | Before | Now |
|---|---|---|
| Live heap after indexing | 1,303 MB | **47 MB** |
| Heap committed | 2.9–4.4 GB | **76 MB** |
| Index on disk | 819 MB | 324 MB |
| First index / reopen from cache | 32.6 s / 6.8 s | 22–26 s / **1.5 s** |

<details>
<summary><b>Full speed gate, and how to run it</b></summary>

```bash
./gradlew :bench:speedGate                                   # synthetic 50,000-class jar
powershell -File bench/corpus/fetch.ps1                      # or: sh bench/corpus/fetch.sh
./gradlew :bench:speedGate -Pcorpus=bench/corpus/data        # real libraries from Maven Central
```

`-Pcorpus` also accepts a single archive, such as an EAR. Timings vary with machine load.

| Target | Goal | Synthetic 50k classes | 300 MB EAR |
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

In the synthetic archive nearly every method leads to every other one, so each call trace visits all 400,000 methods; the slowest is the first, which reads all callers once.

The other EAR values predate the word index. On 28 Dec, with 9.4 M instead of 5.5 M symbols, three runs gave 74–97 s for the first index (scaled), 13 s for reopening, 87–161 ms per keystroke and 21–39 ms for find usages. Of the 13 s, 11 s are Windows opening one unpacked WAR with 395,000 entries, which every program has to wait for.

Each run deletes the caches of earlier runs under `bench/build/speed-gate`.

</details>

<details>
<summary><b>Memory and storage</b></summary>

Settings and `plugins/` live in `~/.javalens` (change it with `-Djavalens.home=…`). Caches live in `~/.javalens/cache`:

| Folder | Contents |
|---|---|
| `cache/index` | One immutable segment file per archive, keyed by content hash and memory-mapped: a front-coded string pool, bit-packed columns, trigram bitmaps over distinct names, references sorted by source |
| `cache/nested` | Compressed nested archives (such as a WAR's `WEB-INF/lib` jars inside an EAR), extracted once so they are read from disk instead of held in memory |
| `cache/decompiled` | Decompiled sources; only the last 16 M characters stay in memory |

**Settings › Storage** moves the cache folder, sets the size limit (2 GB by default; the least recently used files go first, never files of the current session) and clears the caches. Large archives index in batches: search works on each finished batch while the status bar shows progress. The packaged app may use up to half the machine's RAM, and hands unused memory back to the OS when idle. **Tools › Memory Report** shows where memory and disk go.

</details>

---

## 🏗️ Architecture

JavaLens is a multi-module Gradle build. The engine has no UI code, so the desktop app, the legacy Swing app and the CLI all share it.

```mermaid
flowchart TD
    fx["javalens-ui-fx<br/><i>JavaFX desktop app</i>"]
    swing["javalens-ui-swing<br/><i>first UI, legacy</i>"]
    cli["javalens-cli<br/><i>picocli</i>"]
    common["javalens-ui-common<br/><i>commands, search, Markdown</i>"]
    core["javalens-core<br/><i>workspace, services</i>"]
    index["javalens-index<br/><i>symbols, references, call graph</i>"]
    vfs["javalens-vfs<br/><i>archives as files</i>"]
    dec["javalens-decompiler<br/><i>registry, cache, fallback</i>"]
    api["javalens-api<br/><i>SPI and models</i>"]

    subgraph engines["Decompiler engines"]
        vf["Vineflower"]
        cfr["CFR"]
        bc["Bytecode"]
    end

    fx --> common
    swing --> common
    common --> core
    cli --> core
    core --> index --> vfs --> api
    core --> dec --> api
    core --> bc
    core -. runtime .-> vf
    core -. runtime .-> cfr
    engines --> api
```

<details>
<summary><b>What each module does</b></summary>

| Module | Contents |
|---|---|
| `javalens-api` | SPI and models: `Archive`, `Entry`, `ByteSource`, `ArchiveHandler`, `DecompilerEngine`, `LineMap` |
| `javalens-vfs` | Its own ZIP central-directory reader (ZIP64, prepended data); nested archives read in place; detection by content; zip-bomb limits; folders, single class files, `jrt:/` |
| `javalens-index` | One-pass ASM indexer, columnar symbol table, trigram bitmaps, reference table, type graph and call graph; compact segment files (front-coded strings, bit-packed columns, Roaring bitmaps) cached by content hash and memory-mapped; ranked queries |
| `javalens-decompiler` | Engine registry, time budget and fallback chain, memory and disk decompile cache; engines `engine-vineflower`, `engine-cfr`, `engine-bytecode` (ASM Textifier and frame inspector) |
| `javalens-core` | Workspace, background scheduler, source service, symbol resolver, usages, export, stack traces, instruction search, recompile check, plugins, cache cleanup, memory report |
| `javalens-ui-common` | Everything a desktop UI needs without a toolkit: commands, shortcuts, layout, session, search, hierarchy and call trace models, Java lexer, themes, icons, Markdown rendering |
| `javalens-ui-fx` | The desktop app: JavaFX 21 and AtlantaFX, its own code view, Inter and JetBrains Mono, and the packages |
| `javalens-ui-swing` | The first desktop app (Swing, FlatLaf, RSyntaxTextArea), still runnable with `./gradlew :javalens-ui-swing:run`, no longer packaged |
| `javalens-cli` | The command line, built on picocli |
| `javalens-testkit` | Builds realistic sample archives for tests and demos |
| `bench` | Speed gate and synthetic corpus generator |

More: [module overview](docs/module-overview.md) · [architecture and build plan](docs/JavaLens%20—%20Next-Gen%20Java%20Decompiler%20Architecture%20&%20Build%20Plan.md)

</details>

<details>
<summary><b>Notes for contributors</b></summary>

- **Design system:** screens are built only from the components in `com.javalens.fx.components`. `./gradlew :javalens-ui-fx:gallery` shows each one in every state, and `DesignRulesTest` fails when a screen goes around them.
- **Themes:** all colours come from `ThemePalette` in `javalens-ui-common`; `ThemePaletteTest` keeps every text and highlight pair readable.
- **Icons:** [Lucide](https://lucide.dev) (ISC licence, see `javalens-ui-common/src/main/resources/com/javalens/ui/icons/LICENSE-lucide.txt`). The app icon masters are in `javalens-ui-common/src/main/resources/com/javalens/ui/branding/`; run `./gradlew :javalens-ui-swing:brandingPictures` after changing them.
- **Plugins:** a jar in `~/.javalens/plugins` with `META-INF/javalens-plugin.properties` (`id`, `name`, `version`, `apiVersion=1`) contributes `DecompilerEngine` or `ArchiveHandler` implementations through `META-INF/services`.
- **Scripted runs:** `-Djavalens.demo="waitIndex;command:gotoClass;type:OrderService;press:Enter;waitText;shot:out.png;exit"` drives the app for smoke checks and screenshots (steps are in `com.javalens.fx.dev.DemoScript`). `-Djavalens.newInstance=true` keeps it apart from a window that is already open.

</details>

---

## 🗺️ Roadmap

Planned but not in this build:

- [ ] Procyon engine
- [ ] Archive diff
- [ ] Rename, comments and mapping files
- [ ] Scripting
- [ ] Kotlin awareness
- [ ] v2.0: editing, Android, live JVM, debugging

JD-Core is deliberately left out because of its GPLv3 licence.

---

<div align="center">

Built with <a href="https://github.com/Vineflower/vineflower">Vineflower</a>, <a href="https://github.com/leibnitz27/cfr">CFR</a>, <a href="https://asm.ow2.io">ASM</a>, <a href="https://openjfx.io">JavaFX</a>, <a href="https://github.com/mkpaz/atlantafx">AtlantaFX</a>, <a href="https://github.com/commonmark/commonmark-java">commonmark-java</a>, <a href="https://mermaid.js.org">Mermaid</a> and <a href="https://lucide.dev">Lucide</a>.

<sub>If JavaLens helps you, give it a ⭐ on GitHub.</sub>

</div>
