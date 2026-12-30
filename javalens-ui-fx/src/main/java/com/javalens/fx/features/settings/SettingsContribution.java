package com.javalens.fx.features.settings;

import com.javalens.fx.workbench.Contribution;
import com.javalens.fx.workbench.Editor;
import com.javalens.fx.workbench.EditorArea.How;
import com.javalens.fx.workbench.EditorProvider;
import com.javalens.fx.workbench.Workbench;
import com.javalens.ui.common.editor.Place;
import com.javalens.ui.common.platform.Command;
import com.javalens.ui.common.platform.Command.Menu;

/** All settings on one tab, with a search over every page. */
public final class SettingsContribution implements Contribution {
    private static final String KEY = "settings";

    /** What the tab shows; there is one. */
    private enum Input { SETTINGS }

    @Override
    public void contribute(Workbench w) {
        w.addEditor(new EditorProvider() {
            @Override
            public Object accept(Object input) {
                return input instanceof Input ? input : null;
            }

            @Override
            public Editor open(Object accepted) {
                return new SettingsEditor(w, accepted);
            }

            @Override
            public String key(Object accepted) {
                return KEY;
            }

            @Override
            public Object find(String key) {
                return KEY.equals(key) ? Input.SETTINGS : null;
            }
        });
        w.services().commands().add(
                Command.of("settings", "Settings", () -> w.editors().open(Input.SETTINGS)).icon("settings").in(Menu.FILE, 40, 1),
                Command.of("keyboardShortcuts", "Keyboard Shortcuts", () -> w.editors().open(Input.SETTINGS, at(Page.KEYMAP), How.KEEP)).icon("keyboard").in(Menu.HELP, 0, 1));
        w.services().preferences().onChange(() -> w.editors().editors().forEach(e -> {
            if (e instanceof SettingsEditor s) {
                s.refresh();
            }
        }));
    }

    static Place at(Page p) {
        return new Place.Left(p.name(), 1, 1, 1, 0);
    }
}
