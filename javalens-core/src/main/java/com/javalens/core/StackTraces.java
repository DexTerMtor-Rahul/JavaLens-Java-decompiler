package com.javalens.core;

import com.javalens.index.Sym;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Finds stack-trace frames ({@code at a.b.C.m(C.java:42)}) in pasted or logged text. */
public final class StackTraces {
    private static final Pattern FRAME = Pattern.compile(
            "at\\s+(?:[\\w.$@-]*/)*((?:[\\w$]+\\.)+[\\w$]+)\\.([\\w$<>]+)\\(([^:)]*)(?::(\\d+))?\\)");

    private StackTraces() {
    }

    /**
     * One frame.
     *
     * @param start      offset of the frame in the text
     * @param end        end offset
     * @param className  binary class name, e.g. {@code com.acme.Foo$Bar}
     * @param method     method name
     * @param fileName   source file from the trace
     * @param line       original line, or 0
     */
    public record Frame(int start, int end, String className, String method, String fileName, int line) {
        public String internalName() {
            return className.replace('.', '/');
        }

        /** The top-level class: {@code com/acme/Foo} for {@code com.acme.Foo$Bar}. */
        public String outerInternalName() {
            String n = internalName();
            int d = n.indexOf('$', n.lastIndexOf('/') + 1);
            return d > 0 ? n.substring(0, d) : n;
        }
    }

    /** A call as Java prints it: {@code at com.acme.Foo$Bar.run(Foo.java:42)}. A type stands for its static initialiser. */
    public static String frame(Sym s, int line) {
        String outer = s.owner().substring(s.owner().lastIndexOf('/') + 1);
        int nested = outer.indexOf('$', 1);
        return "at " + s.owner().replace('/', '.') + "." + (s.kind().isType() ? "<clinit>" : s.jvmName())
                + "(" + (nested < 0 ? outer : outer.substring(0, nested)) + ".java" + (line > 0 ? ":" + line : "") + ")";
    }

    public static List<Frame> parse(String text) {
        List<Frame> out = new ArrayList<>();
        Matcher m = FRAME.matcher(text);
        while (m.find()) {
            int line = m.group(4) == null ? 0 : Integer.parseInt(m.group(4));
            out.add(new Frame(m.start(1), m.end(), m.group(1), m.group(2), m.group(3), line));
        }
        return out;
    }
}
