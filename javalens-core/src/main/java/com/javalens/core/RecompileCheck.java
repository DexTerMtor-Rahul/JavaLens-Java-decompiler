package com.javalens.core;

import com.javalens.api.vfs.Archive;
import com.javalens.index.IndexedArchive;
import com.javalens.index.Segment;

import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.FileObject;
import javax.tools.ForwardingJavaFileManager;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileManager;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.StandardLocation;
import javax.tools.ToolProvider;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Compiles decompiled source in memory against the workspace's classes, to show whether an
 * engine's output "recompiles". Workspace classes are served lazily from the archives; JDK
 * classes come from the running JDK.
 */
public final class RecompileCheck {

    /** Outcome: errors counted from javac diagnostics. */
    public record Result(boolean available, boolean ok, int errors, List<String> messages, long millis) {
    }

    private RecompileCheck() {
    }

    public static Result check(Workspace ws, Archive context, String internalName, String source) {
        long t0 = System.nanoTime();
        JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
        if (javac == null) {
            return new Result(false, false, 0, List.of("No Java compiler in this runtime"), 0);
        }
        Map<String, List<String>> byPackage = new HashMap<>();
        for (IndexedArchive ia : ws.index().archives()) {
            Segment s = ia.segment();
            for (int t : s.typeSymbols()) {
                String n = s.owner(t);
                if (n.equals(internalName) || n.startsWith(internalName + "$")) {
                    continue;
                }
                int slash = n.lastIndexOf('/');
                String pkg = slash < 0 ? "" : n.substring(0, slash).replace('/', '.');
                byPackage.computeIfAbsent(pkg, k -> new ArrayList<>()).add(n);
            }
        }
        DiagnosticCollector<JavaFileObject> diags = new DiagnosticCollector<>();
        StandardJavaFileManager std = javac.getStandardFileManager(diags, null, StandardCharsets.UTF_8);
        JavaFileManager fm = new ForwardingJavaFileManager<>(std) {
            @Override
            public Iterable<JavaFileObject> list(Location location, String packageName, Set<JavaFileObject.Kind> kinds,
                                                 boolean recurse) throws IOException {
                if (location == StandardLocation.CLASS_PATH && kinds.contains(JavaFileObject.Kind.CLASS)) {
                    List<JavaFileObject> out = new ArrayList<>();
                    for (String n : byPackage.getOrDefault(packageName, List.of())) {
                        out.add(new WorkspaceClass(n, ws, context));
                    }
                    return out;
                }
                return super.list(location, packageName, kinds, recurse);
            }

            @Override
            public String inferBinaryName(Location location, JavaFileObject file) {
                if (file instanceof WorkspaceClass wc) {
                    return wc.internalName.replace('/', '.');
                }
                return super.inferBinaryName(location, file);
            }

            @Override
            public boolean hasLocation(Location location) {
                return location == StandardLocation.CLASS_PATH || super.hasLocation(location);
            }

            @Override
            public JavaFileObject getJavaFileForOutput(Location location, String className, JavaFileObject.Kind kind,
                                                       FileObject sibling) {
                return new SimpleJavaFileObject(URI.create("mem:///out/" + className.replace('.', '/') + kind.extension), kind) {
                    @Override
                    public OutputStream openOutputStream() {
                        return new ByteArrayOutputStream();
                    }
                };
            }
        };
        JavaFileObject unit = new SimpleJavaFileObject(URI.create("mem:///" + internalName + ".java"), JavaFileObject.Kind.SOURCE) {
            @Override
            public CharSequence getCharContent(boolean ignoreEncodingErrors) {
                return source;
            }
        };
        boolean ok;
        try {
            ok = javac.getTask(null, fm, diags, List.of("-proc:none", "-nowarn", "-implicit:none", "-XDsuppressNotes"),
                    null, List.of(unit)).call();
        } catch (RuntimeException e) {
            return new Result(true, false, 1, List.of(e.toString()), (System.nanoTime() - t0) / 1_000_000);
        }
        List<String> msgs = new ArrayList<>();
        int errors = 0;
        for (Diagnostic<? extends JavaFileObject> d : diags.getDiagnostics()) {
            if (d.getKind() == Diagnostic.Kind.ERROR) {
                errors++;
                if (msgs.size() < 20) {
                    msgs.add("line " + d.getLineNumber() + ": " + d.getMessage(null));
                }
            }
        }
        return new Result(true, ok && errors == 0, errors, msgs, (System.nanoTime() - t0) / 1_000_000);
    }

    /** A workspace class served to javac on demand. */
    private static final class WorkspaceClass extends SimpleJavaFileObject {
        final String internalName;
        private final Workspace ws;
        private final Archive context;

        WorkspaceClass(String internalName, Workspace ws, Archive context) {
            super(URI.create("mem:///cp/" + internalName + ".class"), Kind.CLASS);
            this.internalName = internalName;
            this.ws = ws;
            this.context = context;
        }

        @Override
        public InputStream openInputStream() throws IOException {
            byte[] b = ws.classBytes(internalName, context);
            if (b == null) {
                throw new IOException("class not found: " + internalName);
            }
            return new ByteArrayInputStream(b);
        }

        @Override
        public boolean isNameCompatible(String simpleName, Kind kind) {
            String s = internalName.substring(internalName.lastIndexOf('/') + 1);
            return kind == Kind.CLASS && s.equals(simpleName);
        }
    }
}
