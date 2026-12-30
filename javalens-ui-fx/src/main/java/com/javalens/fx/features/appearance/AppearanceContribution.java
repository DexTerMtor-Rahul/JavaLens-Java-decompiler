package com.javalens.fx.features.appearance;

import com.javalens.fx.theme.AppTheme;
import com.javalens.fx.workbench.Contribution;
import com.javalens.fx.workbench.Workbench;
import com.javalens.ui.common.platform.Command;
import com.javalens.ui.common.platform.Command.Menu;
import com.javalens.ui.common.platform.Commands;
import com.javalens.ui.common.platform.Preferences;
import com.javalens.ui.common.theme.ThemePalette;

import java.util.List;

/** The three themes, the density of the rows and how letters are smoothed. */
public final class AppearanceContribution implements Contribution {
    @Override
    public void contribute(Workbench w) {
        Preferences preferences = w.services().preferences();
        preferences.follow(s -> List.of(ThemePalette.byName(s.theme).id(), s.compactRows, s.softText), x ->
                AppTheme.apply(ThemePalette.byName(preferences.get().theme), preferences.get().compactRows, preferences.get().softText));
        Commands commands = w.services().commands();
        List<Command> themes = List.of(theme(w, "themeDark", "Dark", ThemePalette.DARK), theme(w, "themeLight", "Light", ThemePalette.LIGHT),
                theme(w, "themeHC", "High Contrast", ThemePalette.HIGH_CONTRAST));
        commands.add(themes.toArray(Command[]::new));
        commands.add(Command.menu("theme", "Theme", () -> themes).icon("sun").in(Menu.VIEW, 60, 1),
                Command.of("compact", "Compact Rows", () -> preferences.change(s -> s.compactRows = !s.compactRows))
                        .checked(() -> preferences.get().compactRows).in(Menu.VIEW, 60, 2));
    }

    private static Command theme(Workbench w, String id, String label, ThemePalette p) {
        return Command.of(id, label + " Theme", () -> w.services().preferences().change(s -> s.theme = p.id())).choice(() -> AppTheme.palette() == p);
    }
}
