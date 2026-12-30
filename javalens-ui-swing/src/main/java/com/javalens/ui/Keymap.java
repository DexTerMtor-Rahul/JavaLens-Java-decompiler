package com.javalens.ui;

import com.javalens.ui.common.platform.Keybindings;

import javax.swing.KeyStroke;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Keyboard shortcuts by action id as Swing key strokes. The presets are in {@link Keybindings},
 * shared with the JavaFX UI. Shift Shift (Search Everywhere) is handled separately.
 */
public final class Keymap {
    private Keymap() {
    }

    /** action id → shortcuts for a preset. */
    public static Map<String, List<KeyStroke>> forPreset(String preset) {
        Map<String, List<KeyStroke>> m = new LinkedHashMap<>();
        Keybindings.of(Keybindings.Preset.of(preset)).forEach((id, keys) -> {
            if (!Keybindings.ONLY_NEW_UI.contains(id)) {
                m.put(id, keys.stream().map(k -> KeyStroke.getKeyStroke(k.key(), (k.ctrl() ? InputEvent.CTRL_DOWN_MASK : 0)
                        | (k.alt() ? InputEvent.ALT_DOWN_MASK : 0) | (k.shift() ? InputEvent.SHIFT_DOWN_MASK : 0))).toList());
            }
        });
        return m;
    }

    public static String text(KeyStroke k) {
        if (k == null) {
            return "";
        }
        String mods = InputEvent.getModifiersExText(k.getModifiers());
        String key = KeyEvent.getKeyText(k.getKeyCode());
        return mods.isEmpty() ? key : mods + "+" + key;
    }

    public static String first(Map<String, List<KeyStroke>> m, String id) {
        List<KeyStroke> l = m.get(id);
        return l == null || l.isEmpty() ? null : text(l.get(0));
    }
}
