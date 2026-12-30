package com.javalens.ui.common.platform;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A key with the modifiers held down, written as {@code Ctrl+Alt+Left}. {@code key} is the virtual
 * key code, which Swing's KeyEvent and JavaFX's KeyCode have in common.
 */
public record Shortcut(int key, boolean ctrl, boolean alt, boolean shift) {
    private static final Map<String, Integer> CODES = new LinkedHashMap<>();
    private static final Map<Integer, String> NAMES = new HashMap<>();

    static {
        for (char c = 'A'; c <= 'Z'; c++) {
            name(String.valueOf(c), c);
        }
        for (char c = '0'; c <= '9'; c++) {
            name(String.valueOf(c), c);
            name("Num " + c, 96 + c - '0');
        }
        for (int f = 1; f <= 12; f++) {
            name("F" + f, 111 + f);
        }
        name("Backspace", 8);
        name("Tab", 9);
        name("Enter", 10);
        name("Esc", 27);
        name("Space", 32);
        name("Page Up", 33);
        name("Page Down", 34);
        name("End", 35);
        name("Home", 36);
        name("Left", 37);
        name("Up", 38);
        name("Right", 39);
        name("Down", 40);
        name("Insert", 155);
        name("Delete", 127);
        name(",", 44);
        name("-", 45);
        name(".", 46);
        name("/", 47);
        name(";", 59);
        name("=", 61);
        name("[", 91);
        name("\\", 92);
        name("]", 93);
        name("`", 192);
        name("'", 222);
        name("+", 521);
        name("Num *", 106);
        name("Num +", 107);
        name("Num -", 109);
    }

    private static void name(String text, int code) {
        CODES.put(text.toLowerCase(java.util.Locale.ROOT), code);
        NAMES.put(code, text);
    }

    /** Reads what {@link #text()} writes; throws IllegalArgumentException for anything else. */
    public static Shortcut parse(String text) {
        boolean ctrl = false;
        boolean alt = false;
        boolean shift = false;
        String rest = text.strip();
        while (true) {
            int plus = rest.indexOf('+');
            String part = plus <= 0 ? "" : rest.substring(0, plus);
            if (part.equalsIgnoreCase("Ctrl")) {
                ctrl = true;
            } else if (part.equalsIgnoreCase("Alt")) {
                alt = true;
            } else if (part.equalsIgnoreCase("Shift")) {
                shift = true;
            } else {
                break;
            }
            rest = rest.substring(plus + 1);
        }
        Integer code = CODES.get(rest.toLowerCase(java.util.Locale.ROOT));
        if (code == null) {
            throw new IllegalArgumentException("Not a shortcut: " + text);
        }
        return new Shortcut(code, ctrl, alt, shift);
    }

    /** False for keys without a name, for example Shift on its own. */
    public static boolean isKey(int code) {
        return NAMES.containsKey(code);
    }

    public String text() {
        return (ctrl ? "Ctrl+" : "") + (alt ? "Alt+" : "") + (shift ? "Shift+" : "") + NAMES.getOrDefault(key, "Key " + key);
    }

    @Override
    public String toString() {
        return text();
    }
}
