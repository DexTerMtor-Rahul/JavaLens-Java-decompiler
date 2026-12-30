# JavaLens

A decompiler and archive browser: open a `.jar`, `.war`, `.ear`, `.class` or a loose source/text
file, and look inside it — decompiled source, bytecode, hex, or now, a rendered **Preview** for
Markdown.

## Modules

```mermaid
graph TD
    subgraph UI["Desktop UIs"]
        FX["javalens-ui-fx<br/>(JavaFX, active)"]
        SWING["javalens-ui-swing<br/>(Swing, legacy)"]
    end
    CLI["javalens-cli"]
    COMMON["javalens-ui-common<br/>(shared UI logic, Markdown/Mermaid rendering)"]
    CORE["javalens-core<br/>(Workspace, Settings)"]
    subgraph ENGINES["Decompiler engines"]
        BYTECODE["engine-bytecode"]
        CFR["engine-cfr"]
        VINEFLOWER["engine-vineflower"]
    end
    DECOMPILER["javalens-decompiler"]
    INDEX["javalens-index<br/>(symbols, usages)"]
    VFS["javalens-vfs<br/>(archives as files)"]
    API["javalens-api"]

    FX --> COMMON
    SWING --> COMMON
    SWING --> CORE
    CLI --> CORE
    COMMON --> CORE
    CORE --> DECOMPILER
    CORE --> INDEX
    CORE --> VFS
    CORE --> BYTECODE
    DECOMPILER --> API
    BYTECODE --> API
    CFR --> API
    VINEFLOWER --> API
    INDEX --> VFS
    VFS --> API
```

## Opening a file: project, or just a tab?

A `.class` or any other single file opens straight into an editor tab. Only a real container
(jar, war, ear, zip, a folder, the JDK itself) becomes a root in the Project panel.

```mermaid
sequenceDiagram
    participant U as You
    participant W as Workbench
    participant WS as Workspace
    participant VFS as Vfs

    U->>W: drag & drop a file
    W->>WS: open(path)
    WS->>VFS: open(path)
    VFS-->>WS: Archive

    alt loose file (.class, .java, .txt, .md, ...)
        WS-->>W: Archive (kept out of the roots)
        W->>W: open directly in an editor tab
    else real container (jar, war, ear, zip, folder, JDK)
        WS->>WS: add to roots, start indexing
        WS-->>W: Archive
        W->>W: show it in the Project panel
    end
```

## The views of a file

| View      | Default for             | Shows                                   |
|-----------|--------------------------|-------------------------------------------|
| Preview   | `.md` files                | Rendered Markdown, Mermaid diagrams included |
| Source    | `.class` files              | Decompiled Java                             |
| Text      | everything else text-like   | The raw text, syntax-coloured               |
| Bytecode  | `.class` files, on request   | JVM bytecode instructions                   |
| Hex       | binary files, on request     | Raw bytes                                   |

> This file is a real test fixture: a plain code block below should stay a code block, never a
> diagram.

```java
class Hello {
    void run() {
        System.out.println("not mermaid, just a code block");
    }
}
```
