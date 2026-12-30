package com.javalens.ui.common.platform;

import com.javalens.core.JavaLens;
import com.javalens.core.JavaLensHome;
import com.javalens.ui.common.platform.Keybindings.Preset;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class OwnKeysTest {
    @TempDir
    Path home;
    private JavaLens lens;
    private Keybindings keys;
    private OwnKeys own;

    @BeforeEach
    void start() {
        lens = new JavaLens(new JavaLensHome(home), false);
        Services s = Services.of(lens, Runnable::run);
        keys = s.keys();
        own = new OwnKeys(s.preferences(), keys);
    }

    @AfterEach
    void stop() {
        lens.close();
    }

    private static Shortcut key(String text) {
        return Shortcut.parse(text);
    }

    @Test
    void aNewKeyWorksAtOnceAndIsTakenFromItsOwner() {
        own.set("compact", key("Ctrl+N"), false);
        assertThat(keys.command(key("Ctrl+N"))).isEqualTo("compact");
        assertThat(keys.text("gotoClass")).isNull();
        assertThat(own.isChanged("gotoClass")).as("it was not changed itself").isFalse();
        own.reset("compact");
        assertThat(keys.command(key("Ctrl+N"))).as("the owner has it back").isEqualTo("gotoClass");
        assertThat(own.count()).isZero();
    }

    @Test
    void anotherKeyCanStandBesideTheFirst() {
        own.set("open", key("Ctrl+Shift+O"), true);
        assertThat(keys.of("open")).containsExactly(key("Ctrl+Shift+O"), key("Ctrl+O"));
        own.set("find", key("Ctrl+Shift+O"), false);
        assertThat(keys.of("open")).as("only that one goes").containsExactly(key("Ctrl+O"));
        assertThat(lens.settings().ownKeys).containsEntry("find", List.of("Ctrl+Shift+O"));
    }

    @Test
    void theKeyOfThePresetIsNoChange() {
        own.set("open", key("Ctrl+Shift+O"), false);
        own.set("open", key("Ctrl+O"), false);
        assertThat(own.count()).isZero();
    }

    @Test
    void aKeyCanBeTakenAwayAndStaysAwayInOtherPresets() {
        own.remove("bookmark");
        assertThat(keys.command(key("F11"))).isNull();
        keys.use(Preset.ECLIPSE, lens.settings().ownKeys);
        assertThat(keys.of("bookmark")).isEmpty();
        own.resetAll();
        assertThat(lens.settings().ownKeys).isEqualTo(Map.of());
    }

    @Test
    void keysWithAFixedMeaningAreRefused() {
        assertThat(OwnKeys.refuse(key("Ctrl+C"))).contains("already has a meaning");
        assertThat(OwnKeys.refuse(key("K"))).contains("Hold Ctrl or Alt");
        assertThat(OwnKeys.refuse(key("Shift+K"))).contains("Hold Ctrl or Alt");
        assertThat(OwnKeys.refuse(key("F8"))).isNull();
        assertThat(OwnKeys.refuse(key("Shift+F8"))).isNull();
        assertThat(OwnKeys.refuse(key("Alt+K"))).isNull();
    }
}
