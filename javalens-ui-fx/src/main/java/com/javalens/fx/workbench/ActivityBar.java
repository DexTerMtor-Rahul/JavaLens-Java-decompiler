package com.javalens.fx.workbench;

import com.javalens.fx.components.Availability;
import com.javalens.fx.components.Buttons;
import com.javalens.fx.components.Icon;
import com.javalens.fx.components.Menus;
import com.javalens.ui.common.platform.Command;
import com.javalens.ui.common.platform.Dock;
import com.javalens.ui.common.platform.Layout;
import com.javalens.ui.common.platform.Services;
import javafx.scene.control.Button;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * An icon for every view, open or not, grouped by the side it opens at. A lit icon is open; a click
 * opens or hides it.
 */
final class ActivityBar extends VBox {
    private final Services services;
    private final Docks docks;
    private final CommandMenus menus;
    private final Map<String, ToggleButton> buttons = new LinkedHashMap<>();
    /** Which view was where when the buttons were made. */
    private List<List<Layout.View>> shown = List.of();

    ActivityBar(Services services, Docks docks, CommandMenus menus) {
        this.services = services;
        this.docks = docks;
        this.menus = menus;
        getStyleClass().add("jl-activity-bar");
        services.layout().onChange(this::refresh);
        services.keys().onChange(() -> {
            shown = List.of();
            refresh();
        });
        refresh();
    }

    private void refresh() {
        List<List<Layout.View>> now = List.of(services.layout().in(Dock.LEFT), services.layout().in(Dock.RIGHT), services.layout().in(Dock.BOTTOM));
        if (!now.equals(shown)) {
            shown = now;
            build();
        }
        buttons.forEach((id, b) -> b.setSelected(services.layout().isOpen(id)));
    }

    private void build() {
        buttons.clear();
        getChildren().clear();
        for (List<Layout.View> group : shown) {
            if (!group.isEmpty() && !getChildren().isEmpty()) {
                Region line = new Region();
                line.getStyleClass().add("jl-activity-line");
                getChildren().add(line);
            }
            for (Layout.View v : group) {
                ToggleButton b = Buttons.activity(v.icon(), v.title(), menus.key(v.id()));
                b.setOnAction(e -> {
                    if (services.layout().isOpen(v.id())) {
                        docks.hide(v.id());
                    } else {
                        docks.show(v.id());
                    }
                    b.setSelected(services.layout().isOpen(v.id()));
                });
                b.setOnContextMenuRequested(e -> {
                    Menus.context(docks.placeMenu(v.id())).show(b, e.getScreenX(), e.getScreenY());
                    e.consume();
                });
                buttons.put(v.id(), b);
                getChildren().add(b);
            }
        }
        Region space = new Region();
        VBox.setVgrow(space, Priority.ALWAYS);
        getChildren().add(space);
        if (services.commands().has("settings")) {
            Command c = services.commands().get("settings");
            Button b = menus.button("settings");
            b.setGraphic(Icon.large(c.icon()));
            Availability.set(b, services.commands().unavailable(c));
            getChildren().add(b);
        }
    }
}
