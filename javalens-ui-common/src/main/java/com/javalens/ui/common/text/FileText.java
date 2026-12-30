package com.javalens.ui.common.text;

import java.nio.charset.StandardCharsets;

/** Files that may or may not be text. */
public final class FileText {
    private static final int HEAD = 4096;

    private FileText() {
    }

    /** With line ends as the views want them. */
    public static String of(byte[] bytes) {
        String s = new String(bytes, StandardCharsets.UTF_8);
        return (s.startsWith("\uFEFF") ? s.substring(1) : s).replace("\r\n", "\n").replace('\r', '\n');
    }

    /** A zero byte, or many control characters, in the first part never happen in text. */
    public static boolean isBinary(byte[] b) {
        int n = Math.min(b.length, HEAD);
        int control = 0;
        for (int i = 0; i < n; i++) {
            int c = b[i] & 0xFF;
            if (c == 0) {
                return true;
            }
            if (c < 9 || c > 13 && c < 32) {
                control++;
            }
        }
        return control * 10 > n;
    }
}
