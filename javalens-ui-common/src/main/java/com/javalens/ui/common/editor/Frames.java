package com.javalens.ui.common.editor;

import com.javalens.engine.bytecode.FrameInspector;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Maps a line of Textifier output back to its method and to the frame before that instruction. */
public final class Frames {
    private static final Pattern METHOD_HEADER = Pattern.compile("^  (?:[\\w ]+ )?([\\w$<>]+)(\\(.*)$");

    /** Instruction text plus locals and stack, formatted for display. */
    public record FrameInfo(String insn, String locals, String stack) {
    }

    private Frames() {
    }

    /** Start offset of the method header line above {@code lineStart}, or -1. */
    private static int headerStart(String text, int lineStart) {
        int p = lineStart;
        while (p > 0) {
            int prev = text.lastIndexOf('\n', p - 2) + 1;
            String l = text.substring(prev, p - 1);
            if (l.startsWith("  ") && !l.startsWith("   ") && !l.startsWith("  //") && !l.startsWith("  @")) {
                return prev;
            }
            if (!l.startsWith(" ") && !l.isEmpty()) {
                return -1; // reached class level
            }
            p = prev;
        }
        return -1;
    }

    /** The analysed method containing the line at {@code lineStart}, or null. */
    public static FrameInspector.MethodFrames methodAt(String text, byte[] classBytes, int lineStart) {
        int h = headerStart(text, lineStart);
        if (h < 0) {
            return null;
        }
        int e = text.indexOf('\n', h);
        String header = text.substring(h, e < 0 ? text.length() : e);
        Matcher m = METHOD_HEADER.matcher(header);
        if (!m.find()) {
            return null;
        }
        String rest = m.group(2);
        int sp = rest.indexOf(' ');
        String desc = sp < 0 ? rest : rest.substring(0, sp);
        try {
            return FrameInspector.analyze(classBytes, m.group(1), desc);
        } catch (RuntimeException ex) {
            return null;
        }
    }

    /** Frame before the instruction on the line at {@code lineStart}, or null. */
    public static FrameInfo frameAt(String text, byte[] classBytes, int lineStart, String insnText) {
        if (insnText.isEmpty()) {
            return null;
        }
        FrameInspector.MethodFrames mf = methodAt(text, classBytes, lineStart);
        if (mf == null) {
            return null;
        }
        int h = headerStart(text, lineStart);
        String body = text.substring(h, lineStart);
        int seen = 0;
        for (String l : body.split("\n")) {
            if (l.strip().equals(insnText)) {
                seen++;
            }
        }
        int n = 0;
        for (FrameInspector.InsnFrame f : mf.insns()) {
            if (f.text().equals(insnText)) {
                if (n == seen) {
                    return new FrameInfo(f.text(), f.locals().isEmpty() ? "—" : String.join(", ", f.locals()),
                            f.stack().isEmpty() ? "—" : String.join(", ", f.stack()));
                }
                n++;
            }
        }
        return null;
    }
}
