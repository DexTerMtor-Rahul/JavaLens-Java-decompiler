# JavaLens — Next-Gen Java Decompiler: Architecture & Build Plan

Nov 30, 2026 · @Rahul Raj

## Executive summary

We will build **JavaLens** (working name), a desktop Java decompiler with an IntelliJ-style IDE interface. It keeps JD-GUI's simple open-browse-read workflow, replaces its rebuilt-every-time index with a persistent, parallel symbol index, and adds the best features of Vineflower, CFR, Recaf, jadx and Bytecode Viewer. v1.0 ships in about 24 weeks with 3 Java engineers; v1.1 follows about 8 weeks later, then v2.0.

The headline changes over JD-GUI 1.6.6 (last commit December 2019):

- **Search results at member level.** JD-GUI search returns only matching files; JavaLens returns the exact method, field or string and jumps to its line.
- **Indexed, not scanned, search.** JD-GUI matches every keystroke with a regex over every key in a HashMap. JavaLens uses a sorted symbol table plus a trigram index, so typing stays fast on million-symbol workspaces.
- **Index once, reopen instantly.** Indexes are cached on disk by archive content hash, so reopening a 200 MB EAR does not re-parse it.
- **Real cross-references.** Find usages, call hierarchy and implementations come from bytecode call sites, not only constant-pool names.
- **Any archive, any depth.** JAR, WAR, EAR, AAR, JMOD, KAR, ZIP, Spring Boot fat JARs and nested archives open without temp-file copies.
- **Choice of decompiler.** Vineflower by default, with CFR, Procyon and JD-Core switchable per class and comparable side by side with the bytecode.
- **Best of other tools.** Bytecode and hex views, string and instruction search, rename, comments, mapping files, a suspicious-code scanner and scripting; editing, Android and live-JVM attach follow in v2.0.
- **IDE look and feel.** IntelliJ-style tool windows, keymap, Search Everywhere and dark theme; see the [UI mockup](https://claude.ai/artifact/4Picj64pGYyjRcCFzKyG2R).

**Decisions to confirm before Phase 0**

- [ ] Licence approach: clean-room design, no GPLv3 code from JD-GUI, JD-Core or Bytecode Viewer (Profinch legal)
- [ ] Team of 3 Java engineers and the 24-week v1.0 timeline
- [ ] Swing + FlatLaf as the UI toolkit
- [ ] Vineflower as default engine; whether to offer JD-Core as a separate plugin
- [ ] Product name (JavaLens is a working name)

## JD-GUI analysis

JD-GUI is a three-module Swing app whose every capability is a plugin found through `java.util.ServiceLoader`; that SPI design is worth keeping, while its indexing and search layers are what limit speed. Analysis is of the public source at [java-decompiler/jd-gui](https://github.com/java-decompiler/jd-gui) (v1.6.6, Java 8, JD-Core 1.1.3, GPLv3).

### Module layout

| Module | Role | Key contents |
| --- | --- | --- |
| `api` | Contracts only | `API` facade, models (`Container`, `Container.Entry`, `Indexes`, `Type`, `TreeNodeData`), 19 feature interfaces (`ContentSearchable`, `UriOpenable`, `PageChangeable`…), 11 SPIs |
| `services` | All implementations | Containers, file loaders, indexers, tree node factories, viewer pages, source savers, preference panels, Maven source loader |
| `app` | Swing shell (MVC) | `App`, `MainController`, controllers + views for Open Type, Type Hierarchy, Search, Go To, Save All, Preferences; a `*Service` per SPI that loads providers |

### The 11 extension points (SPIs)

| SPI | What it does | Shipped providers |
| --- | --- | --- |
| `FileLoader` | Opens a file type from disk | aar, class, ear, jar, java, jmod, kar, log, war, zip |
| `ContainerFactory` | Wraps an opened root as a typed container | Generic, Jar, War, Ear, JavaModule, Kar |
| `TreeNodeFactory` | Builds tree nodes and the viewer page per entry | \~37 (class, package, manifest, web.xml, ejb-jar.xml, XML, JSON, SQL, images…) |
| `TypeFactory` | Reads type outlines for the tree | ClassFile, JavaFile |
| `Indexer` | Feeds the search indexes | class, java, zip, directory, module-info, META-INF/services, web.xml, ejb-jar.xml, XML, text |
| `SourceLoader` | Fetches original sources | Maven Central `-sources.jar` lookup by SHA-1 |
| `SourceSaver` | Exports decompiled source | class, file, directory, package, zip |
| `UriLoader` | Opens `file://` URIs with fragments | File |
| `PanelFactory` | Main panel per container | Container panel |
| `PasteHandler` | Handles pasted text | Stack-trace log page |
| `PreferencesPanel` / `ContextualActionsFactory` | Settings pages, right-click actions | Decompiler, saver, viewer, Maven; Copy qualified name |

### How opening and indexing work today

1. A `FileLoader` matches the extension and mounts the archive with the JDK zip `FileSystem`.
2. A `ContainerFactory` picks the container type by probing for `META-INF/`, `WEB-INF/` or `META-INF/application.xml`.
3. Nested archives (a JAR in `WEB-INF/lib`) are **copied to a temp file** and mounted again.
4. `TreeNodeFactory` providers build the tree lazily; opening a class runs JD-Core and renders it in RSyntaxTextArea.
5. In parallel, one task per opened file (a 2-thread pool) walks every entry. `ClassFileIndexer` reads each class with ASM (`SKIP_CODE`) and the constant pool into 11 `HashMap<String, Collection<Entry>>` indexes: type, constructor, method and field declarations and references, strings, sub-types, modules.
6. Search dialogs wait on those `Future<Indexes>` and filter them.

### Feature inventory

- Open by menu, recent files, drag and drop; single-instance IPC so a second launch opens a tab in the first window
- Package tree with type outline; tabbed viewers with back/forward history
- Decompiled source with syntax colouring, hyperlinks to other types, line-number realignment option
- **Open Type** (Ctrl+Shift+T), **Type Hierarchy** (F4), **Search** (Ctrl+Shift+F: types, constructors, methods, fields, strings, modules; declarations or references), **Go to Line** (Ctrl+L), find in page
- Save one source or **Save All Sources** as a ZIP
- Viewers for MANIFEST.MF, web.xml, ejb-jar.xml, module-info, XML, properties, JSON, SQL, HTML, CSS, JS, images, logs
- Pasted or opened stack traces become clickable links into classes
- Maven Central source attachment; preferences for font, tabs and decompiler options

### Limitations to fix

- **Search is a linear regex scan.** Each query compiles a regex and tests every key of every index; only prefix narrowing is cached.
- **Results stop at file level.** The code carries a TODO to show matching methods and fields; users get a list of classes and must hunt inside them.
- **No persistence.** Indexes live only in memory and are rebuilt on every open; large EARs re-index every session.
- **Limited parallelism.** One indexing task per opened archive on a 2-thread pool; the class indexer is documented as not thread-safe.
- **References are name-only.** Constant-pool method references store the method name without owner or descriptor, so "usages" cannot distinguish overloads or classes.
- **Temp-file copies** for every nested JAR cost disk I/O and time on WARs and EARs with hundreds of libraries.
- **Single, ageing decompiler.** JD-Core only; no per-class fallback when it fails on newer bytecode (records, sealed types, switch patterns).
- **No decompile cache**, no bytecode view, no CLI or batch mode, and no updates since 2019.

## Goals, non-goals and supported formats

The product goal is: open any Java deliverable, see its structure in under a second, and find any symbol in it as you type.

**Goals**

- Feature parity with JD-GUI (every item in the inventory above) in the first release
- Member-level search and find-usages across every open archive, including nested ones
- Persistent, incremental indexes; multi-core indexing
- Pluggable decompiler engines and the same SPI-style extensibility JD-GUI offers
- A headless CLI for batch decompile, export and search (CI, scripting)

**Deferred to v2.0 (see Feature set)**

- Editing and recompiling bytecode (Recaf's territory)
- Android DEX/APK decompilation (jadx's territory); AAR is supported because it holds a `classes.jar`
- Debugging or attaching to running JVMs
- Deobfuscation transformers and string decryption (renaming and mapping import ship in v1.1)

### Archive and file formats

| Format | How it is detected | Special handling |
| --- | --- | --- |
| `.class` | Magic `0xCAFEBABE` | Opened alone or grouped by package; sibling classes in the same folder resolved for inner types |
| `.jar` | ZIP + extension | `META-INF/MANIFEST.MF`, multi-release `META-INF/versions/N/` shown as overlays, `module-info.class` |
| Spring Boot fat JAR | `BOOT-INF/classes` + `BOOT-INF/lib` | Classes and libraries shown as separate roots, nested JARs read in place |
| `.war` | `WEB-INF/` | `WEB-INF/classes` as a classpath root, each `WEB-INF/lib/*.jar` as a child archive, web.xml, JSPs |
| `.ear` | `META-INF/application.xml` | Each module (EJB JAR, WAR, `lib/`) as a child archive; application.xml links to modules |
| `.rar` (JCA) | `META-INF/ra.xml` | Treated like an EAR module |
| `.aar` | `AndroidManifest.xml` + `classes.jar` | Inner `classes.jar` and `libs/*.jar` exposed |
| `.jmod` | `JM` header + ZIP | `classes/` as root, `lib/`, `bin/`, `conf/` shown as resources |
| `.kar` (Karaf) | `repository/` | Maven-layout bundles listed as child archives |
| `.zip`, `.tar.gz`, folders | Content sniffing | Any JARs or classes inside become child archives |
| JDK runtime image (`lib/modules`) | jimage header | Browsed via the `jrt:/` filesystem for JDK classes |
| `.java` | Extension | Shown with syntax colouring and indexed via a parser, as in JD-GUI |

Detection is by content first, extension second, so a renamed archive (for example `app.bin`) still opens correctly. Nesting depth is unlimited; a WAR inside an EAR inside a ZIP works.

## Target architecture

JavaLens has four layers plus a plugin SPI: front ends call only application services, services call core engines, and core engines persist to local storage.

&#91;embedded content: JavaLens architecture · 4 layers + plugin SPI\]

The index is built once per archive and reused by search, navigation and export; nothing in the UI reads an archive directly.

- **Front ends** hold no logic. The desktop app and CLI call the same async, cancellable services API, so a web or LSP front end can be added later.
- **Application services** own user workflows: `Workspace` (open archives, tabs, history, bookmarks), `Search`, `Navigation` (declaration, usages, hierarchy, call graph) and `Export`.
- **Core engines:** the *Archive VFS* presents every archive, nested or not, as one `Entry` tree with lazy byte access; the *Indexer* and *Symbol store* are detailed in the next section; *Decompilers* sit behind one engine interface.
- **Local storage** keeps index segments, decompiled output and settings under `~/.javalens/`.
- **Scheduling:** one priority task scheduler, so the UI thread never does I/O. Order: decompile the open tab > answer a search > index > pre-warm neighbours.

**JD-GUI SPI mapping.** `FileLoader` + `ContainerFactory` merge into one `ArchiveHandler` (detect, open, list children). `TreeNodeFactory` splits into `TreeContributor` (nodes, icons) and `Viewer` (the page). `Indexer` stays but writes records to the shared symbol store instead of per-file HashMaps. `SourceSaver` becomes `Exporter`; `ContextualActionsFactory` becomes `Action`.

## Fast indexing and search

Speed comes from three choices: never decompile to index, index in parallel straight from bytecode, and keep the result as a compact, persisted symbol table that queries in milliseconds.

### Indexing pipeline

1. **Instant tree (no decompression).** Read only each ZIP's central directory to build the file tree; the UI shows the package tree before any class is parsed.
2. **Nested archives in place.** STORED inner JARs (the norm in Spring Boot and many WARs) are read as a byte-range slice of the outer file; DEFLATED ones are inflated once into an in-memory or memory-mapped buffer. No temp-file copies.
3. **Cache check.** Key each archive by size + mtime (fast path), confirmed by xxHash64 of its central directory. A hit loads the stored index segment and skips steps 4 and 5.
4. **Parallel parse.** A work queue of class entries is consumed by a pool sized to CPU cores (Java 21 virtual threads for I/O, a ForkJoin pool for CPU). Each worker runs one ASM `ClassReader` pass:
   - *Declarations:* type, super type, interfaces, access flags, annotations, generic signature, fields, methods with descriptors, source file, line-number table.
   - *Code references:* every `INVOKE*`, `GET/PUTFIELD`, `NEW`, `LDC` string and `INVOKEDYNAMIC` bootstrap (lambdas, string concat) with owner, name, descriptor and source line.
5. **Merge.** Workers emit per-class records into thread-local buffers; a single merger interns strings and appends to the symbol store, so no locks sit on the hot path.
6. **Persist.** Write an immutable index segment per archive to `~/.javalens/index/<hash>.seg`. Opening the same JAR in another workspace reuses it; a common library such as `spring-core` is indexed once on the machine.

Resources are indexed too: XML (web.xml, ejb-jar.xml, Spring and persistence XML), properties, MANIFEST, `META-INF/services`, SQL and text get a full-text trigram index so a bean id or a config key can be found.

### Index data model

| Structure | Contents | Used for |
| --- | --- | --- |
| String pool | Every name and descriptor stored once, referenced by int id | Memory: names repeat heavily across classes |
| Symbol table | Columnar arrays: kind, name id, owner id, descriptor id, flags, archive id, entry id, line | All lookups; \~20 bytes per symbol |
| Sorted name index | Symbol ids sorted by simple name (case-folded) | Prefix search by binary search |
| CamelCase index | Ids keyed by uppercase initials (`gUBI` → `getUserById`) | IDE-style abbreviations |
| Trigram index | Trigram → compressed bitmap of symbol ids (RoaringBitmap) | Substring, wildcard and regex prefilter |
| Reference table | (from symbol, to symbol, kind, line) | Find usages, call hierarchy, callers/callees |
| Type graph | Super type and interface edges, both directions | Hierarchy, implementations, overrides |
| Resource full-text | Trigram postings over text resources | Search in XML, properties, manifests |

### Query engine

- **Plain text:** prefix via binary search, then CamelCase, then substring via trigram bitmap intersection; results ranked exact > prefix > CamelCase > substring, then by archive priority.
- **Wildcards and regex:** trigram prefilter narrows candidates, then the regex runs only on those names, not on every key as JD-GUI does.
- **Scoped and typed queries:** filters by kind (type, method, field, string, annotation, resource), archive, package, visibility, and a small query syntax such as `m:save* in:com.acme.order`, `ann:@Transactional`, `str:"SELECT "`.
- **Signature search:** match on descriptor parts, for example methods returning `BigDecimal` or taking `HttpServletRequest`.
- **Streaming results:** the first 200 hits render as soon as found; the count fills in after. Each query runs on a background thread and is cancelled by the next keystroke.

### Performance targets

Targets to be verified with the benchmark suite in Phase 1; they are goals, not measured results.

| Scenario | Target |
| --- | --- |
| File tree visible for a 200 MB EAR | < 1 s |
| First full index, 50,000 classes, 8 cores | < 15 s |
| Reopen same archive (cached) | < 1 s |
| Keystroke to results, 1 million symbols | < 50 ms p95 |
| Find usages of a method across workspace | < 200 ms |
| Index memory | < 40 bytes per symbol |

## Decompilation engine strategy

JavaLens wraps decompilers behind one `DecompilerEngine` interface, ships Vineflower as the default, and lets the user switch engine per class when output looks wrong.

| Engine | Licence | Strength | Role |
| --- | --- | --- | --- |
| [Vineflower](https://github.com/Vineflower/vineflower) | Apache 2.0 | Actively maintained Fernflower fork; good modern Java support (records, sealed, switch patterns) | Default |
| [CFR](https://github.com/leibnitz27/cfr) | MIT | Robust on odd or obfuscated bytecode; strong lambda and string-switch handling | Fallback 1 |
| [Procyon](https://github.com/mstrobel/procyon) | Apache 2.0 | Readable output for Java 5–8 era code | Optional |
| [JD-Core](https://github.com/java-decompiler/jd-core) | GPLv3 | Fast; matches JD-GUI output users know | Optional plugin, shipped separately (licence, see Risks) |
| Bytecode (ASM Textifier) | BSD | Exact instructions, constant pool, attributes | Always available as a tab |

**Engine contract.** `decompile(ClassRequest) → DecompileResult` where the request carries the target class, its inner classes and a `ClassBytesProvider` that resolves any type from the workspace (needed for correct generics and imports). The result carries source text, a line map (source line → bytecode line) and a symbol map (text range → symbol id) so hyperlinks come from the index instead of re-parsing source with ANTLR as JD-GUI does.

**Runtime behaviour**

- **Outer class as the unit.** Inner and anonymous classes are decompiled with their outer class, then cached together.
- **Timeout and fallback.** Each decompile has a time budget (default 5 s). On timeout or exception the next engine is tried automatically, and the tab shows which engine produced the output.
- **Isolation.** Engines run in a dedicated pool; a crash in one engine never freezes the UI. An optional out-of-process mode runs engines in a child JVM for hostile inputs.
- **Cache.** Decompiled output is stored in an LRU cache in memory and an on-disk cache keyed by (class bytes hash, engine, engine version, options), so reopening a class is instant.
- **Pre-warming.** When a class is opened, its neighbours in the same package are decompiled in the background at low priority.
- **Line alignment.** JD-GUI's realign-line-numbers option is kept, using the line map, so stack-trace line numbers land on the right statement.
- **Compare view.** Two engines side by side for the same class, with diff highlighting.

## Feature set: best of other decompilers

JavaLens adopts the strongest feature of each popular tool so one app covers reading, analysing and (in v2) patching Java code. v1.0 is the 24-week roadmap below; v1.1 adds about 8 weeks of analyst features; v2.0 adds editing, Android and live-JVM work.

| Area | Feature | Taken from | How it works in JavaLens | Release |
| --- | --- | --- | --- | --- |
| Decompile | Modern Java 17–21+ output (records, sealed types, pattern switch) | [Vineflower](https://vineflower.org/), [CFR](https://benf.org/other/cfr/index.html) | Vineflower as default engine, CFR as first fallback | v1.0 |
| Decompile | Switch engine per class, automatic fallback | [Recaf](https://github.com/Col-E/Recaf), [Bytecode Viewer](https://github.com/Konloch/bytecode-viewer) | Engine picker in each editor tab; failed engines fall through to the next | v1.0 |
| Decompile | Engine options (lambdas, enum and assert sugar, duplicate-member renaming) | [CFR](https://benf.org/other/cfr/index.html), [Vineflower](https://vineflower.org/) | Settings page built from each engine's option list, saved per project | v1.0 |
| Decompile | Multithreaded batch decompile | [Vineflower](https://vineflower.org/) | Parallel Save All and CLI export | v1.0 |
| Decompile | Fallback when a method fails | [jadx](https://github.com/skylot/jadx), [CFR](https://benf.org/other/cfr/index.html) | Failed method shown as commented bytecode; rest of class still readable | v1.0 |
| Decompile | Kotlin, Scala, Groovy awareness | [CFR](https://benf.org/other/cfr/index.html), [Vineflower](https://vineflower.org/) plugins | Detect Kotlin metadata; pick a Kotlin-aware engine; restore original names | v1.1 |
| Views | Side-by-side panes: any engine, bytecode or hex in each | [Bytecode Viewer](https://github.com/Konloch/bytecode-viewer) | Split editor with up to 3 panes, scroll-synced by line map | v1.0 |
| Views | Bytecode view with local and stack state | [Recaf](https://github.com/Col-E/Recaf) assembler | Read-only disassembly; hover an instruction to see locals and stack | v1.0 |
| Views | Hex view | [Bytecode Viewer](https://github.com/Konloch/bytecode-viewer) | Hex tab for any entry, class or resource | v1.0 |
| Search | Search strings, numbers, member references, instruction patterns | [Recaf](https://github.com/Col-E/Recaf), [Bytecode Viewer](https://github.com/Konloch/bytecode-viewer) | `str:`, `num:`, `ref:`, `insn:` query prefixes on the symbol index | v1.0 |
| Search | All strings in a workspace | [Bytecode Viewer](https://github.com/Konloch/bytecode-viewer) "Show All Strings" | Strings tool window with filter and jump-to-use | v1.0 |
| Search | Jump to declaration, find usage | [jadx](https://github.com/skylot/jadx), IntelliJ IDEA | Driven by the reference table, works across nested archives | v1.0 |
| Search | Full-text search in decompiled code | [jadx](https://github.com/skylot/jadx) | Opt-in background decompile of all classes into a code-text index | v1.1 |
| Annotate | Rename classes, methods, fields | [Recaf](https://github.com/Col-E/Recaf), [jadx](https://github.com/skylot/jadx) | Rename overlay applied to every view; the archive is untouched | v1.1 |
| Annotate | Comments on decompiled code | [jadx](https://github.com/skylot/jadx) | Comments anchored to symbol + bytecode offset, so they survive engine switches | v1.1 |
| Annotate | Import and export mapping files | [Recaf](https://github.com/Col-E/Recaf), [CFR](https://benf.org/other/cfr/index.html) `--obfuscationpath`, [jadx](https://github.com/skylot/jadx) | ProGuard, Tiny, SRG and Enigma formats | v1.1 |
| Annotate | Project files | [jadx](https://github.com/skylot/jadx) | `.javalens` project: archives, renames, comments, bookmarks, open tabs | v1.1 |
| Export | Export as Gradle or Maven project | [jadx](https://github.com/skylot/jadx) | Sources + resources + generated build file | v1.0 |
| Analyse | Suspicious-code scanner | [Bytecode Viewer](https://github.com/Konloch/bytecode-viewer) Malicious Code Scanner | Rules for `Runtime.exec`, reflection, class loading, sockets, crypto; results in a tool window | v1.1 |
| Extend | Plugins and scripts over the class model | [Bytecode Viewer](https://github.com/Konloch/bytecode-viewer) (Groovy), [Recaf](https://github.com/Col-E/Recaf), [jadx](https://github.com/skylot/jadx) | Java plugins via SPI (v1.0); script console in Groovy or JShell (v1.1) | v1.0 / v1.1 |
| Extend | Full CLI | [Recaf](https://github.com/Col-E/Recaf), [jadx](https://github.com/skylot/jadx) | `javalens` command with the same engines and index | v1.0 |
| Edit | Bytecode assembler and editing | [Recaf](https://github.com/Col-E/Recaf) | Edit a method in assembler text; frames recomputed | v2.0 |
| Edit | Recompile decompiled Java, even with missing classes | [Recaf](https://github.com/Col-E/Recaf) | In-app compiler with stub generation; save patched archive | v2.0 |
| Edit | Deobfuscation transformers, string decrypters | [Recaf](https://github.com/Col-E/Recaf), [Bytecode Viewer](https://github.com/Konloch/bytecode-viewer) | Transformer pipeline run before indexing | v2.0 |
| Live | Attach to a running JVM | [Recaf](https://github.com/Col-E/Recaf) | Browse and decompile loaded classes via an agent | v2.0 |
| Android | APK, DEX, AAB input, smali view, resources | [jadx](https://github.com/skylot/jadx), [Bytecode Viewer](https://github.com/Konloch/bytecode-viewer) | DEX converted to class files on load; smali as an extra view | v2.0 |
| Debug | Debug through decompiled code | [jadx](https://github.com/skylot/jadx) (smali), IntelliJ IDEA | JDWP debugger with breakpoints on decompiled lines via line maps | v2.0 |

Licences checked: Recaf MIT, jadx Apache 2.0, Luyten (Procyon GUI) Apache 2.0. Bytecode Viewer is copyleft, so like JD-GUI only its ideas are reused, not its code.

## IDE-style UI

JavaLens looks and behaves like a modern IDE in the IntelliJ IDEA style: a slim main toolbar, tool-window stripes on three edges, tabbed editors in the centre and a status bar. Anyone who uses an IDE daily can use it without learning anything new. Mockup: [JavaLens — IDE-style UI design](https://claude.ai/artifact/4Picj64pGYyjRcCFzKyG2R) (main window, Search Everywhere, engine compare).

### Screens

**Main window.** Project tree on the left, decompiled class in the centre with code-vision hints, Structure on the right, Find usages at the bottom, indexing progress in the status bar.

&#91;image: JavaLens main window: project tree, decompiled OrderService, structure panel, find usages and status bar\]

**Search Everywhere (Shift Shift).** One box ranks members, classes, strings and resources as you type; a CamelCase query `plcOrd` finds `placeOrder`.

&#91;image: JavaLens Search Everywhere popup with grouped results for the query plcOrd\]

**Compare engines.** Vineflower, CFR and bytecode side by side, scroll-synced by line map, with differences tinted and a stack/locals inspector.

&#91;image: JavaLens compare view: Vineflower, CFR and bytecode panes for OrderService.placeOrder\]

### Window layout

- **Main toolbar:** app menu, workspace switcher (`order-service.ear ▾`), back/forward, engine picker, Search Everywhere field, settings
- **Left stripe:** Project, Bookmarks, Strings, Security scanner (top); Find, Log (bottom)
- **Right stripe:** Structure, Type hierarchy, Call hierarchy
- **Editor:** tabs, breadcrumbs, a Source | Bytecode | Hex | Compare switcher, an info banner (engine, time, class version, "Attach sources"), and code-vision hints above members ("4 usages")
- **Bottom tool window:** Find usages, search results, log and stack traces, grouped archive › class › line
- **Status bar:** breadcrumb, indexing progress, index size, active engine, Java version, memory

Tool windows dock, float, split and auto-hide; layouts are saved per workspace.

### Tool windows

| Tool window | Edge | Shortcut | Shows |
| --- | --- | --- | --- |
| Project | Left | Alt+1 | Archive and package tree, nested archives, JDK runtime |
| Bookmarks | Left | Alt+2 | Bookmarks and user comments |
| Strings | Left | Alt+3 | Every string constant, filterable |
| Security scanner | Left | Alt+4 | Suspicious-code findings (v1.1) |
| Structure | Right | Alt+7 | Members of the current class, synced with the caret |
| Type hierarchy | Right | Ctrl+H | Super and sub types across archives |
| Call hierarchy | Right | Ctrl+Alt+H | Callers and callees |
| Find | Bottom | Alt+F7 | Usages and search results |
| Log | Bottom | Alt+0 | Pasted stack traces with clickable frames, app log |

### Keymap

| Action | Shortcut |
| --- | --- |
| Search Everywhere | Shift Shift |
| Go to class | Ctrl+N |
| Go to symbol | Ctrl+Alt+Shift+N |
| Go to declaration | Ctrl+B / Ctrl+Click |
| Find usages | Alt+F7 |
| File structure popup | Ctrl+F12 |
| Go to line | Ctrl+G |
| Find in editor | Ctrl+F |
| Recent files | Ctrl+E |
| Back / Forward | Ctrl+Alt+Left / Right |
| Switch engine for this class | Alt+E |
| Toggle Source / Bytecode | Ctrl+Shift+B |
| Rename symbol (v1.1) | Shift+F6 |

Shortcuts follow IntelliJ IDEA defaults; an Eclipse keymap preset and the JD-GUI shortcuts (Ctrl+Shift+T, F4, Ctrl+L) are offered as alternatives.

### Look and implementation

- **Themes:** Light (default), Dark and High contrast, built on [FlatLaf](https://github.com/JFormDesigner/FlatLaf), which ships IntelliJ-style light and dark looks for Swing
- **Fonts:** Inter (or system UI font) for the interface, JetBrains Mono for code, both open-licence; editor zoom with Ctrl+wheel
- **Syntax colours:** keywords, strings, annotations, fields and declarations coloured as in modern IDE dark themes; the symbol under the caret and its usages are highlighted
- **Icons:** an original line-icon set with coloured kind badges (C class, I interface, m method, f field); no JetBrains assets, so there is no trademark or licence issue
- **Docking:** a tool-window manager on top of Swing (stripes, docked or floating panels, saved layouts)
- **Other screens:** welcome screen with recent workspaces and drag-and-drop, Settings in a searchable tree, export and archive-diff dialogs

The Compare screen is where Bytecode Viewer's side-by-side panes meet Recaf's stack view: up to three panes (any engine or bytecode), scroll synced by line map, differences tinted, and a frame inspector showing locals and stack for the selected instruction.

## Tech stack and project structure

Recommended: Java 21 LTS with Swing + FlatLaf, because it reuses proven components (RSyntaxTextArea, as JD-GUI and jadx-gui do), ships as one native-looking app per OS, and keeps the whole stack in one language.

| Concern | Choice | Why |
| --- | --- | --- |
| Runtime | Java 21 LTS | Virtual threads, records, pattern matching; modern ZIP and `jrt:/` APIs |
| UI toolkit | Swing + [FlatLaf](https://github.com/JFormDesigner/FlatLaf) | Mature, fast tree/table models for 100k+ nodes, light/dark themes |
| Code editor | [RSyntaxTextArea](https://github.com/bobbylight/RSyntaxTextArea) | Folding, marks, hyperlinks; same component JD-GUI uses |
| Bytecode | [ASM](https://asm.ow2.io/) | Fastest class reader; also powers the bytecode view |
| Bitmaps | [RoaringBitmap](https://github.com/RoaringBitmap/RoaringBitmap) | Compressed posting lists for trigram search |
| Hashing | xxHash (zero-allocation-hashing) | Cheap archive and class fingerprints for caches |
| Index storage | Custom segment files, memory-mapped | Instant load, no DB server; Lucene kept as a fallback option if needs grow |
| CLI | picocli | `javalens decompile`, `export`, `search`, `index` |
| Build | Gradle (Kotlin DSL), JUnit 5, JMH | Benchmarks live beside tests |
| Packaging | `jlink` + `jpackage` | Bundled runtime: .msi/.exe, .dmg, .deb/.rpm; plus a plain runnable JAR |

Alternatives considered: **JavaFX** (nicer styling, but weaker large-tree performance and a thinner code-editor ecosystem) and **Tauri or Electron with a Java backend** (modern web UI, but two runtimes, IPC overhead and a larger install). Either can be revisited later because the UI only talks to the application-services layer.

### Gradle modules

```
javalens/
  javalens-api/          SPI interfaces + models (like JD-GUI api)
  javalens-vfs/          archive detection, nested readers, entry model
  javalens-index/        ASM indexer, symbol store, segment format, query engine
  javalens-decompiler/   engine interface, cache, line/symbol maps
    engine-vineflower/   engine-cfr/   engine-procyon/   engine-bytecode/
  javalens-core/         workspace, navigation, search, export services
  javalens-ui-swing/     desktop app
  javalens-cli/          headless commands
  plugins/               jd-core engine, Maven source loader, extra viewers
  bench/                 JMH benchmarks + sample archive corpus
```

The `api` module keeps JD-GUI's idea of small capability interfaces and `ServiceLoader` discovery, extended with a plugin manifest (id, version, API version) and loading from a `plugins/` folder, so extensions no longer need a hand-built classpath.

## Roadmap

v1.0 ships in about 24 weeks with 3 Java engineers, building the engine before the UI so the speed claims are proven early.

&#91;embedded content: Roadmap · 5 phases, about 24 weeks\]

The Phase 1 gate is the one that matters: if the index misses the performance targets on the test corpus, fix the store before any UI work starts. A usable internal build (JD-GUI parity) exists at week 14. Team size and durations are planning assumptions to confirm.

After v1.0: **v1.1** (about weeks 25 to 32) adds rename, comments, mappings, project files, Kotlin awareness, full-text code search, the scanner and scripting. **v2.0** adds editing, recompiling, Android, live-JVM attach and debugging.

## Risks, licensing and testing

The biggest risk is licensing, not engineering: JD-GUI and JD-Core are GPLv3, so JavaLens must reuse JD-GUI's *design*, not its code, unless the company accepts GPLv3 for the product. This is not legal advice; confirm with Profinch's legal team before Phase 1.

| Risk | Impact | Mitigation |
| --- | --- | --- |
| GPLv3 code copied from JD-GUI or JD-Core | Whole app must be GPLv3 | Clean-room implementation of the architecture; JD-Core offered only as a separately distributed plugin, or dropped |
| Decompiler fails on new bytecode (Java 22+) or obfuscated code | Blank or wrong source | Multi-engine fallback, bytecode tab always available, engine upgrades via plugins |
| Index memory on very large workspaces (20+ EARs) | UI slowdown, OOM | Columnar store, memory-mapped segments, per-archive unload, a configurable heap in the launcher |
| Stale caches after archive changes | Wrong results | Size + mtime + central-directory hash check on open; manual "Rebuild index" |
| Malicious archives (zip bombs, path traversal, huge entries) | Crash or disk fill | Entry size and ratio limits, no extraction to disk, out-of-process engine mode |
| Swing look feels dated | Adoption | FlatLaf themes, IDE-like shortcuts; UI layer is replaceable |

### Testing

- **Corpus:** a fixed set of real archives (Spring Boot fat JAR, multi-module EAR, WAR with 200+ libs, JDK `jmods`, an AAR, a Karaf KAR, classes from Java 8, 11, 17 and 21, plus obfuscated samples)
- **Unit and golden tests:** index contents per sample class; decompile output snapshots per engine
- **Recompile check:** decompiled sources of the corpus recompiled with `javac`; the pass rate per engine is tracked over time
- **JMH benchmarks** for indexing throughput, query latency and memory per symbol, run in CI with regression alerts against the targets above
- **UI tests** with AssertJ Swing for open, search and navigate flows

## Sources

- [JD-GUI source](https://github.com/java-decompiler/jd-gui): `api`, `services` and `app` modules, `ClassFileIndexerProvider`, `SearchInConstantPoolsController`, `GenericContainer`, `MainController` (read for this analysis)
- [JD-Core](https://github.com/java-decompiler/jd-core), [Vineflower](https://github.com/Vineflower/vineflower), [CFR](https://github.com/leibnitz27/cfr), [Procyon](https://github.com/mstrobel/procyon)
- [ASM](https://asm.ow2.io/), [RSyntaxTextArea](https://github.com/bobbylight/RSyntaxTextArea), [FlatLaf](https://github.com/JFormDesigner/FlatLaf), [RoaringBitmap](https://github.com/RoaringBitmap/RoaringBitmap)

* Feature research: [Vineflower site](https://vineflower.org/), [CFR site](https://benf.org/other/cfr/index.html), [Recaf](https://github.com/Col-E/Recaf), [jadx](https://github.com/skylot/jadx), [Bytecode Viewer README](https://www.github.com/Konloch/bytecode-viewer/blob/b4d4de7d15cddeb63b7f95c3c0771a659ff709c1/README.md), [Luyten](https://sourceforge.net/mirror/luyten/)
* UI mockup: [JavaLens — IDE-style UI design](https://claude.ai/artifact/4Picj64pGYyjRcCFzKyG2R)
