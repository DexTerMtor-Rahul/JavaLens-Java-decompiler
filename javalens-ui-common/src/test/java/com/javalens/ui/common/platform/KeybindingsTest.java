package com.javalens.ui.common.platform;

import com.javalens.ui.common.platform.Keybindings.Preset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class KeybindingsTest {

    @ParameterizedTest
    @EnumSource(Preset.class)
    void noKeyRunsTwoCommands(Preset p) {
        assertThat(new Keybindings(p, Map.of()).clashes()).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(Preset.class)
    void everyKeyCanBeReadBack(Preset p) {
        Keybindings.of(p).forEach((id, keys) -> keys.forEach(k -> assertThat(Shortcut.parse(k.text())).as(id).isEqualTo(k)));
    }

    @Test
    void readsModifiersAndNamedKeys() {
        assertThat(Shortcut.parse("Ctrl+Alt+Left")).isEqualTo(new Shortcut(37, true, true, false));
        assertThat(Shortcut.parse("Ctrl++")).isEqualTo(new Shortcut(521, true, false, false));
        assertThat(Shortcut.parse("ctrl+shift+f")).hasToString("Ctrl+Shift+F");
        assertThat(Shortcut.parse("F11").text()).isEqualTo("F11");
        assertThat(Shortcut.parse("Shift+Page Up").text()).isEqualTo("Shift+Page Up");
        for (String bad : List.of("", "Ctrl+", "Ctrl+Foo", "Super+A")) {
            assertThatThrownBy(() -> Shortcut.parse(bad)).as(bad).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void ownKeysReplaceThoseOfThePreset() {
        Keybindings k = new Keybindings(Preset.INTELLIJ, Map.of("open", List.of("Ctrl+Shift+O"), "find", List.of()));
        assertThat(k.text("open")).isEqualTo("Ctrl+Shift+O");
        assertThat(k.command(Shortcut.parse("Ctrl+O"))).isNull();
        assertThat(k.text("find")).isNull();
        assertThat(k.command(Shortcut.parse("Ctrl+Shift+O"))).isEqualTo("open");
    }

    @Test
    void aClashIsReportedWithBothCommands() {
        Keybindings k = new Keybindings(Preset.INTELLIJ, new TreeMap<>(Map.of("find", List.of("Ctrl+N"), "open", List.of("Ctrl+N"))));
        assertThat(k.clashes()).hasSize(1).hasEntrySatisfying(Shortcut.parse("Ctrl+N"), ids -> assertThat(ids).containsExactlyInAnyOrder("open", "find"));
    }

    @Test
    void anOwnKeyIsTakenFromThePreset() {
        Keybindings k = new Keybindings(Preset.JDGUI, Map.of("open", List.of("Ctrl+N")));
        assertThat(k.command(Shortcut.parse("Ctrl+N"))).isEqualTo("open");
        assertThat(k.text("gotoClass")).as("its other key stays, and nothing is shown that doesn't work").isEqualTo("Ctrl+Shift+T");
        assertThat(k.clashes()).isEmpty();
    }

    @Test
    void aKeyNobodyCanReadIsPassedOver() {
        Keybindings k = new Keybindings(Preset.INTELLIJ, Map.of("open", List.of("Ctrl+Foo", "Ctrl+Shift+O")));
        assertThat(k.text("open")).isEqualTo("Ctrl+Shift+O");
    }

    @Test
    void switchingThePresetTellsTheListeners() {
        Keybindings k = new Keybindings(Preset.INTELLIJ, Map.of());
        int[] told = {0};
        k.onChange(() -> told[0]++);
        k.use(Preset.ECLIPSE, Map.of());
        assertThat(told[0]).isEqualTo(1);
        assertThat(k.command(Shortcut.parse("F3"))).isEqualTo("declaration");
    }
}
