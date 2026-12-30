package com.javalens.fx.workbench;

import com.javalens.fx.components.Availability;
import com.javalens.fx.components.Buttons;
import com.javalens.fx.components.Icon;
import com.javalens.fx.components.Logo;
import com.javalens.fx.components.MenuStrip;
import com.javalens.fx.components.SearchBox;
import com.javalens.fx.components.WindowButtons;
import com.javalens.fx.theme.WindowFrame;
import com.javalens.fx.theme.WindowFrame.Part;
import com.javalens.ui.common.icons.Glyph;
import com.javalens.ui.common.platform.Command;
import com.javalens.ui.common.platform.Commands;
import com.javalens.ui.common.platform.Dock;
import com.javalens.ui.common.platform.Keybindings;
import com.javalens.ui.common.platform.Services;
import com.javalens.ui.common.theme.DesignTokens;
import javafx.css.PseudoClass;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import javafx.stage.WindowEvent;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * The title bar: icon and menus at the left, Back, Forward and the way into the search in the
 * middle of the window, the panels and the window buttons at the right. Where the window has to
 * keep the title bar of the system, this is the row below it, without the icon and the window buttons.
 */
final class TitleRow extends Region implements WindowFrame.Bar {
    private static final PseudoClass INACTIVE = PseudoClass.getPseudoClass("inactive");
    /** The command that opens and closes the panels of a side, and the icon for it. */
    private static final Map<Dock, String> PANELS = new EnumMap<>(Map.of(Dock.LEFT, "panel-left", Dock.BOTTOM, "panel-bottom", Dock.RIGHT, "panel-right"));

    private static final double SEARCH_SHARE = 0.38;
    private static final double SEARCH_LEAST = 160;
    /** Down to this width it gets shorter to stay in the middle; below that it moves aside first. */
    private static final double SEARCH_GOOD = 320;
    private static final double SEARCH_MOST = 600;

    private final Commands commands;
    private final CommandMenus menus;
    private final Services services;
    private final StackPane icon = new StackPane(Logo.icon());
    private final HBox around = new HBox();
    private final HBox panels = new HBox();
    private final WindowButtons window = new WindowButtons(this::click);
    private final Map<Dock, ToggleButton> toggles = new EnumMap<>(Dock.class);
    private MenuStrip strip;
    private SearchBox search;
    private Button back;
    private Button forward;
    private Stage stage;
    private String place;

    TitleRow(Services services, CommandMenus menus) {
        this.services = services;
        this.commands = services.commands();
        this.menus = menus;
        getStyleClass().add("jl-title-bar");
        around.getStyleClass().add("jl-title-group");
        panels.getStyleClass().add("jl-title-group");
        setOwnFrame(false);
        services.keys().onChange(this::build); // menus and tooltips show the keys
        services.context().onChange(this::refresh);
        services.layout().onChange(this::refresh);
        build();
    }

    static String command(Dock d) {
        return "toggle" + d.label();
    }

    static String icon(Dock d) {
        return PANELS.get(d);
    }

    private void build() {
        List<Command.Menu> all = List.of(Command.Menu.values());
        strip = new MenuStrip(all.stream().map(Command.Menu::label).toList(),
                label -> menus.menu(all.stream().filter(m -> m.label().equals(label)).findFirst().orElseThrow()));
        back = menus.button("back");
        forward = menus.button("forward");
        search = new SearchBox(menus.key(Keybindings.QUICK_SEARCH), commands.get(Keybindings.QUICK_SEARCH).label(), () -> commands.run(Keybindings.QUICK_SEARCH));
        search.setPlace(place);
        around.getChildren().setAll(back, forward);
        toggles.clear();
        panels.getChildren().clear();
        for (Dock d : List.of(Dock.LEFT, Dock.BOTTOM, Dock.RIGHT)) {
            ToggleButton b = Buttons.toggle(icon(d), commands.get(command(d)).label(), menus.key(command(d)));
            b.setOnAction(e -> {
                commands.run(command(d));
                refresh(); // nothing changed when the command could not run
            });
            toggles.put(d, b);
            panels.getChildren().add(b);
        }
        getChildren().setAll(icon, strip, around, search, panels, window);
        refresh();
    }

    private void refresh() {
        Availability.set(back, commands.unavailable(commands.get("back")));
        Availability.set(forward, commands.unavailable(commands.get("forward")));
        toggles.forEach((d, b) -> {
            boolean open = !services.layout().openIn(d).isEmpty();
            b.setSelected(open);
            ((Icon) b.getGraphic()).show(open ? icon(d) + "-on" : icon(d), Glyph.Tone.NORMAL);
            Availability.set(b, commands.unavailable(commands.get(command(d))));
        });
    }

    /** What is open, for the search box; null for nothing. */
    void setPlace(String name) {
        place = name;
        search.setPlace(name);
    }

    // ------------------------------------------------------------------ the window

    /** Becomes the title bar of a window that isn't shown yet, where the system allows that. */
    void attach(Stage s) {
        stage = s;
        if (WindowFrame.isSupported()) {
            setOwnFrame(true);
            WindowFrame.install(s, this, () -> setOwnFrame(false));
        }
        s.focusedProperty().addListener((o, was, now) -> pseudoClassStateChanged(INACTIVE, !now));
        s.maximizedProperty().addListener((o, was, now) -> window.setMaximized(now));
        window.setMaximized(s.isMaximized());
    }

    /** With the icon and the window buttons, because the system draws none. */
    void setOwnFrame(boolean on) {
        icon.setVisible(on);
        window.setVisible(on);
        requestLayout();
    }

    @Override
    public Part partAt(double x, double y) {
        if (getScene() == null || !contains(sceneToLocal(x, y))) {
            return Part.CONTENT;
        }
        Part button = window.partAt(x, y);
        if (button != Part.CONTENT) {
            return button;
        }
        for (Node n : List.of(strip, around, search, panels)) {
            if (n.contains(n.sceneToLocal(x, y))) {
                return Part.CONTENT;
            }
        }
        return icon.isVisible() && icon.contains(icon.sceneToLocal(x, y)) ? Part.ICON : Part.CAPTION;
    }

    @Override
    public double height() {
        return getHeight();
    }

    @Override
    public void mouse(Part button, boolean down) {
        window.mouse(button, down);
    }

    @Override
    public void click(Part button) {
        switch (button) {
            case MINIMIZE -> stage.setIconified(true);
            case MAXIMIZE -> stage.setMaximized(!stage.isMaximized());
            case CLOSE -> stage.fireEvent(new WindowEvent(stage, WindowEvent.WINDOW_CLOSE_REQUEST));
            default -> {
            }
        }
    }

    // ------------------------------------------------------------------ places

    /** The search is in the middle of the window. When a side needs the room it gets shorter, then it moves, and at last menus go behind "…". */
    @Override
    protected void layoutChildren() {
        double height = getHeight() - snappedBottomInset();
        double gap = DesignTokens.SPACE_2;
        double left = icon.isVisible() ? DesignTokens.BAR : DesignTokens.SPACE_1;
        double buttons = window.isVisible() ? snapSizeX(window.prefWidth(-1)) : 0;
        double tools = snapSizeX(panels.prefWidth(-1));
        double steps = snapSizeX(around.prefWidth(-1)) + DesignTokens.SPACE_1;
        double end = getWidth() - buttons - gap - tools;
        double menuWidth = snapSizeX(strip.fit(end - left - 2 * gap - steps - SEARCH_LEAST));

        double start = left + menuWidth + gap;
        double wanted = steps + Math.max(SEARCH_LEAST, Math.min(SEARCH_MOST, getWidth() * SEARCH_SHARE));
        double centred = 2 * Math.min(getWidth() / 2 - start, end - gap - getWidth() / 2);
        double middle = Math.max(0, Math.min(Math.min(wanted, Math.max(centred, steps + SEARCH_GOOD)), end - gap - start));
        double x = snapPositionX(Math.max(start, Math.min((getWidth() - middle) / 2, end - gap - middle)));

        put(icon, 0, DesignTokens.BAR, height);
        put(strip, left, menuWidth, height);
        put(around, x, steps - DesignTokens.SPACE_1, height);
        put(search, x + steps, middle - steps, height);
        put(panels, end, tools, height);
        window.resizeRelocate(getWidth() - buttons, 0, buttons, height);
    }

    /** In the middle of the height. */
    private void put(Region r, double x, double width, double height) {
        double h = r == icon ? height : Math.min(height, r.prefHeight(width));
        r.resizeRelocate(snapPositionX(x), snapPositionY((height - h) / 2), snapSizeX(Math.max(0, width)), snapSizeY(h));
    }

    @Override
    protected double computePrefWidth(double height) {
        return 0; // as wide as the window
    }
}
