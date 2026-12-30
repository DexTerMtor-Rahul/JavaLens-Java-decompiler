package com.javalens.ui.common.text;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.regex.Pattern;

/** Bytes as people read them: rows of 16 with their text beside, and what can be typed to find some. */
public final class HexText {
    public static final int PER_ROW = 16;
    private static final char[] DIGITS = "0123456789ABCDEF".toCharArray();
    private static final Pattern BYTES = Pattern.compile("(?i)(0x)?[0-9a-f]{2}([\\s,]*(0x)?[0-9a-f]{2})*");

    private HexText() {
    }

    public static int rows(int length) {
        return Math.max(1, (length + PER_ROW - 1) / PER_ROW);
    }

    /** "CA". */
    public static String hex(byte b) {
        return "" + DIGITS[(b >> 4) & 15] + DIGITS[b & 15];
    }

    /** "0000001F". */
    public static String offset(int at) {
        return String.format("%08X", at);
    }

    /** What a byte is as text, "." when it is none. */
    public static char letter(byte b) {
        return b >= 32 && b < 127 ? (char) b : '.';
    }

    /** Bytes from {@code from} to before {@code to} with 16 in a line. */
    public static String copy(byte[] data, int from, int to) {
        StringBuilder sb = new StringBuilder((to - from) * 3);
        for (int i = from; i < to; i++) {
            sb.append(hex(data[i]));
            if (i < to - 1) {
                sb.append((i - from) % PER_ROW == PER_ROW - 1 ? '\n' : ' ');
            }
        }
        return sb.toString();
    }

    /**
     * What to look for: "CA FE BA BE" and "0xCAFE" are bytes, anything else is text. Text of hex
     * digits only, such as "face", is found as text when it is in quotes.
     */
    public static byte[] parse(String typed) {
        String s = typed.strip();
        if (s.length() >= 2 && s.startsWith("\"") && s.endsWith("\"")) {
            return s.substring(1, s.length() - 1).getBytes(StandardCharsets.UTF_8);
        }
        if (BYTES.matcher(s).matches()) {
            String digits = s.replaceAll("(?i)0x|[\\s,]", "");
            byte[] out = new byte[digits.length() / 2];
            for (int i = 0; i < out.length; i++) {
                out[i] = (byte) Integer.parseInt(digits.substring(2 * i, 2 * i + 2), 16);
            }
            return out;
        }
        return typed.getBytes(StandardCharsets.UTF_8);
    }

    /** All places of some bytes, at most {@link TextFinder#LIMIT}. {@code matchCase} counts for letters. */
    public static TextFinder.Matches find(byte[] data, byte[] what, boolean matchCase) {
        int[] starts = new int[16];
        int n = 0;
        boolean cut = false;
        for (int i = 0; what.length > 0 && i <= data.length - what.length; i++) {
            if (isAt(data, i, what, matchCase)) {
                if (n == TextFinder.LIMIT) {
                    cut = true;
                    break;
                }
                if (n == starts.length) {
                    starts = Arrays.copyOf(starts, n * 2);
                }
                starts[n++] = i;
                i += what.length - 1;
            }
        }
        starts = Arrays.copyOf(starts, n);
        int[] ends = new int[n];
        for (int i = 0; i < n; i++) {
            ends[i] = starts[i] + what.length;
        }
        return new TextFinder.Matches(starts, ends, cut);
    }

    private static boolean isAt(byte[] data, int at, byte[] what, boolean matchCase) {
        for (int k = 0; k < what.length; k++) {
            byte a = data[at + k];
            byte b = what[k];
            if (a != b && (matchCase || lower(a) != lower(b))) {
                return false;
            }
        }
        return true;
    }

    private static int lower(byte b) {
        return b >= 'A' && b <= 'Z' ? b + 32 : b;
    }

    /** A position typed by the user: "1F0", "0x1F0", or decimal as "#496"; -1 when it is none. */
    public static int parseOffset(String typed, int length) {
        String s = typed.strip();
        try {
            long at = s.startsWith("#") ? Long.parseLong(s.substring(1).strip()) : Long.parseLong(s.replaceFirst("(?i)^0x", ""), 16);
            return at >= 0 && at < length ? (int) at : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
