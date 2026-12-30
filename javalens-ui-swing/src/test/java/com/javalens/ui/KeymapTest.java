package com.javalens.ui;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import javax.swing.KeyStroke;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Every preset binds each keystroke to at most one action. */
class KeymapTest {

    @ParameterizedTest
    @ValueSource(strings = {"intellij", "eclipse", "jdgui"})
    void noKeystrokeIsBoundTwice(String preset) {
        Map<KeyStroke, List<String>> byKey = new HashMap<>();
        Keymap.forPreset(preset).forEach((id, keys) -> keys.forEach(k -> byKey.computeIfAbsent(k, x -> new ArrayList<>()).add(id)));
        List<String> clashes = new ArrayList<>();
        byKey.forEach((k, ids) -> {
            if (ids.size() > 1) {
                clashes.add(Keymap.text(k) + " → " + ids);
            }
        });
        assertThat(clashes).as(preset).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"intellij", "eclipse", "jdgui"})
    void editorEssentialsAreBound(String preset) {
        Map<String, List<KeyStroke>> m = Keymap.forPreset(preset);
        assertThat(m).containsKeys("find", "findNext", "findPrev", "gotoLine", "declaration", "usages", "zoomIn", "zoomOut",
                "zoomReset", "splitRight", "back", "forward");
    }
}
