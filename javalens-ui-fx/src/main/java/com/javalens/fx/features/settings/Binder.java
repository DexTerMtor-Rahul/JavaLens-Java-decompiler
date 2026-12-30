package com.javalens.fx.features.settings;

import atlantafx.base.controls.ToggleSwitch;
import com.javalens.core.Settings;
import com.javalens.fx.components.Fields;
import com.javalens.ui.common.platform.Preferences;
import javafx.scene.control.ComboBox;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputControl;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Function;

/** Ties controls to the settings: what is changed here counts at once, and what is changed elsewhere shows here. */
final class Binder {
    private final Preferences preferences;
    private final List<Runnable> refresh = new ArrayList<>();

    Binder(Preferences preferences) {
        this.preferences = preferences;
    }

    Settings settings() {
        return preferences.get();
    }

    /** Runs {@code r} after every change of a setting. */
    void onRefresh(Runnable r) {
        refresh.add(r);
    }

    void refresh() {
        refresh.forEach(Runnable::run);
    }

    private <T> void set(Function<Settings, T> get, BiConsumer<Settings, T> set, T value) {
        if (!get.apply(settings()).equals(value)) {
            preferences.change(s -> set.accept(s, value));
        }
    }

    ToggleSwitch onOff(String name, Function<Settings, Boolean> get, BiConsumer<Settings, Boolean> set) {
        ToggleSwitch c = Fields.onOff(name, get.apply(settings()), v -> set(get, set, v));
        onRefresh(() -> c.setSelected(get.apply(settings())));
        return c;
    }

    <T> ComboBox<T> choice(String name, List<T> values, Function<T, String> label, Function<Settings, T> get, BiConsumer<Settings, T> set) {
        ComboBox<T> c = Fields.choice(name, values, get.apply(settings()), label, v -> set(get, set, v));
        onRefresh(() -> c.setValue(get.apply(settings())));
        return c;
    }

    Fields.Number number(String name, int min, int max, int step, String unit, Function<Settings, Integer> get, BiConsumer<Settings, Integer> set) {
        Fields.Number c = Fields.number(name, min, max, get.apply(settings()), step, unit, v -> set(get, set, v));
        onRefresh(() -> c.setValue(Math.max(min, Math.min(max, get.apply(settings())))));
        return c;
    }

    /** @param refuse what is wrong with a text, or null */
    TextField text(String name, String prompt, Function<String, String> refuse, Function<Settings, String> get, BiConsumer<Settings, String> set) {
        TextField f = Fields.text(name, prompt);
        f.setText(get.apply(settings()));
        return complete(f, refuse, get, set);
    }

    <F extends TextInputControl> F complete(F f, Function<String, String> refuse, Function<Settings, String> get, BiConsumer<Settings, String> set) {
        String[] shown = {get.apply(settings())};
        onRefresh(() -> {
            String now = get.apply(settings());
            if (!now.equals(shown[0])) { // not while something is being typed
                shown[0] = now;
                f.setText(now);
            }
        });
        return Fields.complete(f, refuse, v -> {
            set(get, set, v);
            f.setText(get.apply(settings())); // it may be stored in a tidier way
        });
    }
}
