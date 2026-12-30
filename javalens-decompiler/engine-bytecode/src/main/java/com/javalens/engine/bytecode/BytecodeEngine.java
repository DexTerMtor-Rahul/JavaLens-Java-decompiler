package com.javalens.engine.bytecode;

import com.javalens.api.decompile.ClassRequest;
import com.javalens.api.decompile.DecompileResult;
import com.javalens.api.decompile.DecompilerEngine;
import com.javalens.api.decompile.LineMap;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.util.Textifier;
import org.objectweb.asm.util.TraceClassVisitor;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Exact disassembly with ASM's Textifier. Always available and never wrong, so it is the last
 * resort of the fallback chain and the right-hand pane of the compare view.
 */
public final class BytecodeEngine implements DecompilerEngine {
    private static final Pattern LINE_NUMBER = Pattern.compile("^\\s+LINENUMBER (\\d+) ");

    @Override
    public String id() {
        return "bytecode";
    }

    @Override
    public String displayName() {
        return "Bytecode";
    }

    @Override
    public String version() {
        return "ASM 9";
    }

    @Override
    public int fallbackOrder() {
        return 1000;
    }

    @Override
    public boolean producesJava() {
        return false;
    }

    @Override
    public DecompileResult decompile(ClassRequest request) {
        long t0 = System.nanoTime();
        StringBuilder all = new StringBuilder();
        all.append(disassemble(request.bytes()));
        for (Map.Entry<String, byte[]> inner : request.innerClasses().entrySet()) {
            all.append("\n// ---------------------------------------------------------------- ")
                    .append(inner.getKey()).append("\n\n");
            all.append(disassemble(inner.getValue()));
        }
        String text = all.toString();
        return new DecompileResult(id(), text, lineMap(text), (System.nanoTime() - t0) / 1_000_000, List.of());
    }

    public static String disassemble(byte[] bytes) {
        StringWriter sw = new StringWriter();
        new ClassReader(bytes).accept(new TraceClassVisitor(null, new Textifier(), new PrintWriter(sw)), 0);
        return sw.toString().replace("\r\n", "\n");
    }

    /**
     * Maps each instruction line to the source line of the preceding {@code LINENUMBER}, until
     * the method ends.
     */
    static LineMap lineMap(String text) {
        String[] lines = text.split("\n", -1);
        int[] map = new int[lines.length];
        int current = 0;
        for (int i = 0; i < lines.length; i++) {
            String l = lines[i];
            Matcher m = LINE_NUMBER.matcher(l);
            if (m.find()) {
                current = Integer.parseInt(m.group(1));
            } else if (l.isBlank() || !l.startsWith("   ")) {
                // Member headers (two-space indent) and blank lines end the current method body.
                current = 0;
            }
            map[i] = l.isBlank() || l.contains("MAXSTACK") || l.contains("MAXLOCALS") ? 0 : current;
        }
        return new LineMap(map);
    }

    /** Instruction lines of the text, for counting. */
    public static List<String> instructionLines(String text) {
        List<String> out = new ArrayList<>();
        for (String l : text.split("\n")) {
            if (l.startsWith("    ") && !l.isBlank()) {
                out.add(l.strip());
            }
        }
        return out;
    }
}
