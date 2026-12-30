package com.javalens.core;

import com.javalens.api.vfs.Archive;
import com.javalens.api.vfs.Entry;
import com.javalens.api.vfs.EntryKind;
import com.javalens.api.vfs.ArchiveFormat;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Exports decompiled sources: one class, or a whole archive as a folder, a ZIP, or a Maven or
 * Gradle project. Classes are decompiled in parallel.
 */
public final class ExportService {
    private final JavaLens lens;

    ExportService(JavaLens lens) {
        this.lens = lens;
    }

    public enum Layout { SOURCES_ONLY, MAVEN, GRADLE }

    /** Progress callback. */
    public interface Progress {
        void update(int done, int total, String current);

        Progress NONE = (d, t, c) -> {
        };
    }

    /**
     * How each saved source is written (JD-GUI's source saver options).
     *
     * @param originalLineNumbers prefix lines with their original line, {@code /* 42 *}{@code /}, so
     *                            stack traces can be read against the file
     * @param metadataHeader      start with a comment: where the class came from, its Java version
     *                            and the engine
     */
    public record SourceOptions(boolean originalLineNumbers, boolean metadataHeader) {
        public static final SourceOptions PLAIN = new SourceOptions(false, false);
    }

    /** The options remembered in settings. */
    public SourceOptions savedOptions() {
        return new SourceOptions(lens.settings().saveOriginalLineNumbers, lens.settings().saveMetadataHeader);
    }

    /** The text to save for a document under {@code o}. */
    public static String format(SourceDocument doc, SourceOptions o) {
        String text = doc.text();
        if (o.originalLineNumbers() && doc.java() && doc.lineMap() != null && !doc.lineMap().isEmpty()) {
            String[] lines = text.split("\n", -1);
            int width = 1;
            for (int i = 1; i <= lines.length; i++) {
                width = Math.max(width, String.valueOf(doc.lineMap().originalLineOf(i)).length());
            }
            String blank = "/* " + " ".repeat(width) + " */ ";
            StringBuilder sb = new StringBuilder(text.length() + lines.length * (width + 7));
            for (int i = 0; i < lines.length; i++) {
                int orig = doc.lineMap().originalLineOf(i + 1);
                if (lines[i].isEmpty() && orig == 0) {
                    sb.append('\n');
                    continue;
                }
                sb.append(orig > 0 ? "/* " + " ".repeat(width - String.valueOf(orig).length()) + orig + " */ " : blank)
                        .append(lines[i]).append('\n');
            }
            text = sb.substring(0, sb.length() - (text.endsWith("\n") ? 0 : 1));
        }
        if (o.metadataHeader()) {
            text = header(doc) + text;
        }
        return text;
    }

    static String header(SourceDocument doc) {
        StringBuilder where = new StringBuilder(doc.entry().path());
        for (Archive a = doc.archive(); a != null; a = a.parent()) {
            where.insert(0, (a.parent() == null ? a.location() : a.name()) + "!/");
        }
        int major = doc.classMajor();
        String java = major >= 49 ? String.valueOf(major - 44) : major >= 45 ? "1." + (major - 44) : "?";
        return "/*\n"
                + " * Decompiled with JavaLens using " + doc.engineName() + "\n"
                + " * Location: " + where + "\n"
                + " * Java compiler version: " + java + " (" + major + ")\n"
                + " */\n";
    }

    /** Summary of an export. */
    public record Report(int classes, int resources, int failures, List<String> problems, long millis) {
    }

    /** Writes the source of one class to {@code target}. */
    public void exportClass(Entry classEntry, Path target) throws IOException {
        SourceDocument doc = lens.sources().decompile(classEntry, lens.settings().engine);
        Files.createDirectories(target.toAbsolutePath().getParent());
        Files.writeString(target, format(doc, savedOptions()), StandardCharsets.UTF_8);
    }

    /**
     * Exports {@code archive} (classes, resources and nested library jars) to {@code target}: a
     * folder, or a ZIP when the name ends in {@code .zip}.
     */
    public Report exportArchive(Archive archive, Path target, Layout layout, Progress progress, BooleanSupplier cancelled)
            throws IOException {
        return exportArchive(archive, target, layout, null, savedOptions(), progress, cancelled);
    }

    /**
     * Exports the classes and resources under {@code folder} (a package or folder entry, or null
     * for the whole archive) with sources written under {@code options}. A package keeps its
     * package path, so the result drops into a source tree.
     */
    public Report exportArchive(Archive archive, Path target, Layout layout, Entry folder, SourceOptions options,
                                Progress progress, BooleanSupplier cancelled) throws IOException {
        String path = folder == null ? "" : folder.path();
        return exportFolders(archive, target, layout, path.isEmpty() ? List.of() : List.of(path.endsWith("/") ? path : path + "/"), options, progress, cancelled);
    }

    /** What an export writes. */
    public record Contents(int classes, int files, int archives) {
    }

    /** Counts what {@link #exportFolders} would write. {@code files} are the others that are no archives. */
    public static Contents contents(Archive archive, List<String> folders) {
        int classes = 0;
        int files = 0;
        int archives = 0;
        for (Entry e : archive.allEntries()) {
            if (e.isDirectory() || !isIn(e, folders)) {
                continue;
            }
            if (isSource(archive, e)) {
                classes++;
            } else if (e.kind() == EntryKind.ARCHIVE) {
                archives++;
            } else if (e.kind() != EntryKind.CLASS) {
                files++;
            }
        }
        return new Contents(classes, files, archives);
    }

    private static boolean isIn(Entry e, List<String> folders) {
        return folders.isEmpty() || folders.stream().anyMatch(e.path()::startsWith);
    }

    /** Nested classes are in the source of the class around them. */
    private static boolean isSource(Archive archive, Entry e) {
        return e.kind() == EntryKind.CLASS && archive.internalNameOf(e) != null && !e.name().contains("$");
    }

    /**
     * The same for several folders, such as a package that is spread over them. A ZIP gets its name
     * only when it is complete: after a stop or a failure an older one of that name is still there.
     *
     * @param folders paths that end in {@code /}; none for the whole archive
     */
    public Report exportFolders(Archive archive, Path target, Layout layout, List<String> folders, SourceOptions options,
                                Progress progress, BooleanSupplier cancelled) throws IOException {
        long t0 = System.nanoTime();
        boolean zip = target.getFileName().toString().toLowerCase().endsWith(".zip");
        String src = layout == Layout.SOURCES_ONLY ? "" : "src/main/java/";
        String res = layout == Layout.SOURCES_ONLY ? "" : "src/main/resources/";
        String web = layout == Layout.SOURCES_ONLY ? "" : "src/main/webapp/";

        List<Entry> classes = new ArrayList<>();
        List<Entry> others = new ArrayList<>();
        for (Entry e : archive.allEntries()) {
            if (e.isDirectory() || !isIn(e, folders)) {
                continue;
            }
            if (isSource(archive, e)) {
                classes.add(e);
            } else if (e.kind() != EntryKind.CLASS) {
                others.add(e);
            }
        }
        List<String> problems = java.util.Collections.synchronizedList(new ArrayList<>());
        AtomicInteger done = new AtomicInteger();
        int total = classes.size() + others.size();
        Sink sink = zip ? new ZipSink(target) : new DirSink(target);
        try (sink) {
            classes.parallelStream().forEach(e -> {
                if (cancelled.getAsBoolean()) {
                    throw new CancellationException();
                }
                String internal = archive.internalNameOf(e);
                try {
                    SourceDocument doc = lens.sources().decompile(e, lens.settings().engine);
                    sink.write(src + internal + ".java", format(doc, options).getBytes(StandardCharsets.UTF_8));
                } catch (Unwritable ex) {
                    throw ex;
                } catch (IOException | RuntimeException ex) {
                    problems.add(internal + ": " + ex.getMessage());
                }
                progress.update(done.incrementAndGet(), total, internal);
            });
            List<String> libs = new ArrayList<>();
            for (Entry e : others) {
                if (cancelled.getAsBoolean()) {
                    throw new CancellationException();
                }
                String rel = relocate(archive, e, res, web);
                if (e.kind() == EntryKind.ARCHIVE) {
                    String name = libs.contains(e.name()) ? e.path() : e.name(); // two of them can have the same name
                    rel = "libs/" + name;
                    libs.add(name);
                }
                try {
                    sink.write(rel, e.open().readAll());
                } catch (Unwritable ex) {
                    throw ex;
                } catch (IOException | RuntimeException ex) {
                    problems.add(e.path() + ": " + ex.getMessage());
                }
                progress.update(done.incrementAndGet(), total, e.path());
            }
            if (layout == Layout.MAVEN) {
                sink.write("pom.xml", pom(archive, libs).getBytes(StandardCharsets.UTF_8));
            } else if (layout == Layout.GRADLE) {
                sink.write("build.gradle.kts", gradle(archive).getBytes(StandardCharsets.UTF_8));
                sink.write("settings.gradle.kts", ("rootProject.name = \"" + baseName(archive) + "\"\n")
                        .getBytes(StandardCharsets.UTF_8));
            }
            if (cancelled.getAsBoolean()) {
                throw new CancellationException();
            }
            sink.complete();
        } catch (UncheckedIOException e) {
            throw e.getCause();
        }
        return new Report(classes.size(), others.size(), problems.size(), List.copyOf(problems), (System.nanoTime() - t0) / 1_000_000);
    }

    /** Resources under a class root go to resources; WAR web content goes to webapp. */
    private static String relocate(Archive a, Entry e, String res, String web) {
        String p = e.path();
        for (String root : a.classRoots()) {
            if (!root.isEmpty() && p.startsWith(root)) {
                return res + p.substring(root.length());
            }
        }
        if (a.format() == ArchiveFormat.WAR) {
            return web + p;
        }
        return res + p;
    }

    static String baseName(Archive a) {
        String n = a.name();
        int dot = n.lastIndexOf('.');
        return (dot > 0 ? n.substring(0, dot) : n).replaceAll("[^A-Za-z0-9._-]", "-");
    }

    static String pom(Archive a, List<String> libs) {
        String packaging = a.format() == ArchiveFormat.WAR ? "war" : "jar";
        StringBuilder deps = new StringBuilder();
        for (String lib : libs) {
            String id = lib.replaceAll("\\.[a-z]+$", "");
            deps.append("""
                        <dependency>
                          <groupId>local</groupId>
                          <artifactId>%s</artifactId>
                          <version>0</version>
                          <scope>system</scope>
                          <systemPath>${project.basedir}/libs/%s</systemPath>
                        </dependency>
                    """.formatted(id, lib));
        }
        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <!-- Generated by JavaLens from %s -->
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                  <modelVersion>4.0.0</modelVersion>
                  <groupId>decompiled</groupId>
                  <artifactId>%s</artifactId>
                  <version>1.0-SNAPSHOT</version>
                  <packaging>%s</packaging>
                  <properties>
                    <maven.compiler.release>21</maven.compiler.release>
                    <project.build.sourceEncoding>UTF-8</project.build.sourceEncoding>
                  </properties>
                  <dependencies>
                %s  </dependencies>
                </project>
                """.formatted(a.name(), baseName(a), packaging, deps);
    }

    static String gradle(Archive a) {
        String plugin = a.format() == ArchiveFormat.WAR ? "war" : "java";
        return """
                // Generated by JavaLens from %s
                plugins {
                    `%s`
                }

                java {
                    toolchain { languageVersion = JavaLanguageVersion.of(21) }
                }

                repositories { mavenCentral() }

                dependencies {
                    implementation(fileTree("libs") { include("*.jar") })
                }
                """.formatted(a.name(), plugin);
    }

    /** Nothing more can be written, so going on makes no sense. */
    private static final class Unwritable extends UncheckedIOException {
        Unwritable(IOException e) {
            super(e);
        }
    }

    private interface Sink extends AutoCloseable {
        void write(String path, byte[] data);

        /** Everything was written. */
        default void complete() throws IOException {
        }

        @Override
        void close() throws IOException;
    }

    private static final class DirSink implements Sink {
        private final Path root;

        DirSink(Path root) throws IOException {
            this.root = root;
            Files.createDirectories(root);
        }

        @Override
        public void write(String path, byte[] data) {
            Path p = root.resolve(path).normalize();
            if (!p.startsWith(root.normalize())) {
                throw new UncheckedIOException(new IOException("Refusing to write outside the target: " + path));
            }
            try {
                Files.createDirectories(p.getParent());
                Files.write(p, data);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        @Override
        public void close() {
        }
    }

    private static final class ZipSink implements Sink {
        private final Path file;
        private final Path part;
        private final ZipOutputStream zos;
        private final java.util.Set<String> written = new java.util.HashSet<>();
        private boolean complete;

        ZipSink(Path file) throws IOException {
            this.file = file.toAbsolutePath();
            Files.createDirectories(this.file.getParent());
            part = this.file.resolveSibling(file.getFileName() + ".part");
            OutputStream os = Files.newOutputStream(part);
            this.zos = new ZipOutputStream(new java.io.BufferedOutputStream(os, 1 << 16));
        }

        @Override
        public synchronized void write(String path, byte[] data) {
            if (!written.add(path)) {
                return;
            }
            try {
                zos.putNextEntry(new ZipEntry(path));
                zos.write(data);
                zos.closeEntry();
            } catch (IOException e) {
                throw new Unwritable(e);
            }
        }

        @Override
        public void complete() {
            complete = true;
        }

        @Override
        public synchronized void close() throws IOException {
            try {
                zos.close();
                if (complete) {
                    Files.move(part, file, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(part);
            }
        }
    }
}
