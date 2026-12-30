package com.javalens.ui.theme;

import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLaf;
import com.formdev.flatlaf.FlatLightLaf;
import com.formdev.flatlaf.fonts.inter.FlatInterFont;
import com.formdev.flatlaf.fonts.jetbrains_mono.FlatJetBrainsMonoFont;

import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.awt.Color;
import java.awt.Font;
import java.awt.Window;
import java.util.HashMap;
import java.util.Map;

/**
 * Applies a {@link Palette} on top of FlatLaf: UI defaults, fonts (Inter for the interface,
 * JetBrains Mono for code), and notifies components that paint with palette colours.
 */
public final class Theme {
    private static volatile Palette current = Palette.byName(null);

    private static int editorFontSize = 13;
    private static boolean fontsInstalled;

    private Theme() {
    }

    public static Palette p() {
        return current;
    }

    /** Theme switches. */
    public static final com.javalens.ui.Channel THEME = new com.javalens.ui.Channel();
    /** Editor font size changes (zoom). */
    public static final com.javalens.ui.Channel EDITOR_FONT = new com.javalens.ui.Channel();

    /** Runs {@code r} after every theme switch. Prefer {@link #bind} for components that can be closed. */
    public static com.javalens.ui.Channel.Subscription onChange(Runnable r) {
        return THEME.subscribe(r);
    }

    /** Runs {@code r} after the editor font size changes (zoom). */
    public static com.javalens.ui.Channel.Subscription onEditorFont(Runnable r) {
        return EDITOR_FONT.subscribe(r);
    }

    /**
     * Runs {@code r} on theme and editor-font changes while {@code owner} is displayable; dropped
     * when the owner leaves the window (closed editor tab), caught up when it comes back.
     */
    public static void bind(javax.swing.JComponent owner, Runnable r) {
        com.javalens.ui.Channel.bind(owner, r, THEME, EDITOR_FONT);
    }
    public static Font uiFont(int style, float size) {
        return new Font(FlatInterFont.FAMILY, style, Math.round(size));
    }

    /** Inter SemiBold: titles, section headers, badges. */
    public static Font uiSemibold(float size) {
        return new Font(FlatInterFont.FAMILY_SEMIBOLD, Font.PLAIN, Math.round(size));
    }

    public static Font codeFont() {
        return new Font(FlatJetBrainsMonoFont.FAMILY, Font.PLAIN, editorFontSize);
    }

    public static int editorFontSize() {
        return editorFontSize;
    }

    public static void setEditorFontSize(int size) {
        int s = Math.max(8, Math.min(40, size));
        if (s == editorFontSize) {
            return;
        }
        editorFontSize = s;
        EDITOR_FONT.fire();
    }

    /** Installs the palette as the look and feel; safe to call again to switch themes. */
    public static void apply(Palette palette) {
        if (!fontsInstalled) {
            FlatInterFont.install();
            FlatJetBrainsMonoFont.install();
            FlatLaf.setPreferredFontFamily(FlatInterFont.FAMILY);
            FlatLaf.setPreferredMonospacedFontFamily(FlatJetBrainsMonoFont.FAMILY);
            fontsInstalled = true;
        }
        current = palette;
        FlatLaf.setGlobalExtraDefaults(extraDefaults(palette));
        if (palette.dark()) {
            FlatDarkLaf.setup();
        } else {
            FlatLightLaf.setup();
        }
        UIManager.put("defaultFont", uiFont(Font.PLAIN, 13));
        for (Window w : Window.getWindows()) {
            SwingUtilities.updateComponentTreeUI(w);
        }
        THEME.fire();
    }

    // ------------------------------------------------------------------ design scales

    /** Spacing scale (px): use these for paddings and gaps, nothing in between. */
    public static final int SPACE_1 = 4;
    public static final int SPACE_2 = 8;
    public static final int SPACE_3 = 12;
    public static final int SPACE_4 = 16;
    public static final int SPACE_6 = 24;

    /** Type scale (Inter): captions, body, titles, dialog titles, welcome heading. */
    public static final float FONT_CAPTION = 12f;
    public static final float FONT_BODY = 13f;
    public static final float FONT_TITLE = 14f;
    public static final float FONT_DIALOG = 16f;
    public static final float FONT_HERO = 20f;

    /** Corner radii: list/tree rows, controls, popups and cards. */
    public static final int RADIUS_ROW = 6;
    public static final int RADIUS_CONTROL = 8;
    public static final int RADIUS_POPUP = 12;

    /** Height of every tree and list row. */
    public static final int ROW_HEIGHT = 28;

    private static Map<String, String> extraDefaults(Palette p) {
        Map<String, String> m = new HashMap<>();
        String bg = Palette.hex(p.panelBg());
        String elevated = Palette.hex(p.elevated());
        String hover = Palette.hex(p.hover());
        String pressed = Palette.hex(p.pressed());
        String border = Palette.hex(p.border());
        String accent = Palette.hex(p.accent());
        String selection = Palette.hex(p.selection());
        String selectionInactive = Palette.hex(p.selectionInactive());
        m.put("@accentColor", accent);
        m.put("@background", bg);
        m.put("@foreground", Palette.hex(p.text()));
        m.put("@selectionBackground", selection);
        m.put("@selectionForeground", Palette.hex(p.text()));
        m.put("@selectionInactiveBackground", selectionInactive);
        m.put("@selectionInactiveForeground", Palette.hex(p.text()));
        m.put("@disabledForeground", Palette.hex(p.textFaint()));
        // controls
        m.put("Component.borderColor", Palette.hex(p.borderStrong()));
        m.put("Component.disabledBorderColor", border);
        m.put("Component.focusColor", accent);
        m.put("Component.focusedBorderColor", accent);
        m.put("Component.arc", String.valueOf(RADIUS_CONTROL));
        m.put("Button.arc", String.valueOf(RADIUS_CONTROL));
        m.put("TextComponent.arc", String.valueOf(RADIUS_CONTROL));
        m.put("Button.background", elevated);
        m.put("Button.hoverBackground", hover);
        m.put("Button.pressedBackground", pressed);
        m.put("Button.borderColor", Palette.hex(p.borderStrong()));
        m.put("Button.default.background", accent);
        m.put("Button.default.foreground", Palette.hex(p.textOnAccent()));
        m.put("Button.default.hoverBackground", Palette.hex(p.accentHover()));
        m.put("Button.default.borderColor", accent);
        m.put("Button.toolbar.hoverBackground", hover);
        m.put("Button.toolbar.pressedBackground", pressed);
        m.put("ToggleButton.toolbar.selectedBackground", hover);
        m.put("TextField.background", elevated);
        m.put("PasswordField.background", elevated);
        m.put("FormattedTextField.background", elevated);
        m.put("TextArea.background", elevated);
        m.put("Spinner.background", elevated);
        m.put("ComboBox.background", elevated);
        m.put("ComboBox.popupBackground", elevated);
        m.put("CheckBox.icon.selectedBackground", accent);
        m.put("CheckBox.icon.checkmarkColor", Palette.hex(p.textOnAccent()));
        m.put("CheckBox.icon.selectedBorderColor", accent);
        // scrolling
        m.put("ScrollPane.smoothScrolling", "true");
        m.put("ScrollBar.thumbArc", "999");
        m.put("ScrollBar.thumbInsets", "2,2,2,2");
        m.put("ScrollBar.width", "10");
        m.put("ScrollBar.track", bg);
        m.put("ScrollBar.thumb", Palette.hex(p.scrollThumb()));
        m.put("ScrollBar.hoverThumbColor", Palette.hex(p.scrollThumbHover()));
        m.put("ScrollBar.pressedThumbColor", Palette.hex(p.scrollThumbHover()));
        m.put("ScrollBar.hoverTrackColor", bg);
        m.put("Separator.foreground", border);
        // rows: one height everywhere, rounded inset selection
        m.put("Tree.background", bg);
        m.put("Tree.selectionBackground", selection);
        m.put("Tree.selectionInactiveBackground", selectionInactive);
        m.put("Tree.rowHeight", String.valueOf(ROW_HEIGHT));
        m.put("Tree.paintLines", "false");
        m.put("Tree.selectionArc", String.valueOf(RADIUS_ROW));
        m.put("Tree.selectionInsets", "0,4,0,4");
        m.put("List.background", bg);
        m.put("List.selectionBackground", selection);
        m.put("List.selectionInactiveBackground", selectionInactive);
        m.put("List.selectionArc", String.valueOf(RADIUS_ROW));
        m.put("List.selectionInsets", "0,4,0,4");
        m.put("Table.background", bg);
        m.put("Table.selectionBackground", selection);
        m.put("Panel.background", bg);
        // tabs
        m.put("TabbedPane.underlineColor", accent);
        m.put("TabbedPane.inactiveUnderlineColor", Palette.hex(p.textFaint()));
        m.put("TabbedPane.tabHeight", "38");
        m.put("TabbedPane.background", Palette.hex(p.windowBg()));
        m.put("TabbedPane.selectedBackground", Palette.hex(p.editorBg()));
        m.put("TabbedPane.hoverColor", hover);
        m.put("TabbedPane.focusColor", Palette.hex(p.editorBg()));
        m.put("TabbedPane.contentAreaColor", border);
        m.put("TabbedPane.tabSeparatorsFullHeight", "false");
        m.put("TabbedPane.closeHoverBackground", hover);
        m.put("TabbedPane.closeArc", "999");
        // chrome
        m.put("ToolBar.background", Palette.hex(p.windowBg()));
        m.put("TitlePane.unifiedBackground", "true");
        m.put("TitlePane.buttonSize", "46,40");
        m.put("TitlePane.background", Palette.hex(p.windowBg()));
        m.put("TitlePane.inactiveBackground", Palette.hex(p.windowBg()));
        m.put("SplitPane.dividerSize", "1");
        m.put("SplitPaneDivider.style", "plain");
        m.put("SplitPaneDivider.draggingColor", accent);
        m.put("SplitPane.background", border);
        // elevated surfaces: popups, menus, tooltips float above the black chrome
        m.put("Popup.borderColor", Palette.hex(p.borderStrong()));
        m.put("Popup.dropShadowPainted", "true");
        m.put("Popup.borderCornerRadius", String.valueOf(RADIUS_CONTROL));
        m.put("PopupMenu.background", elevated);
        m.put("PopupMenu.borderColor", Palette.hex(p.borderStrong()));
        m.put("PopupMenu.borderCornerRadius", String.valueOf(RADIUS_CONTROL));
        m.put("Menu.background", elevated);
        m.put("MenuItem.background", elevated);
        m.put("MenuItem.selectionBackground", selection);
        m.put("MenuItem.selectionArc", String.valueOf(RADIUS_ROW));
        m.put("MenuItem.selectionInsets", "0,4,0,4");
        m.put("Menu.selectionBackground", selection);
        m.put("CheckBoxMenuItem.selectionBackground", selection);
        m.put("RadioButtonMenuItem.selectionBackground", selection);
        m.put("ToolTip.background", elevated);
        m.put("ToolTip.foreground", Palette.hex(p.text()));
        m.put("ProgressBar.arc", "999");
        m.put("ProgressBar.foreground", accent);
        m.put("ProgressBar.background", Palette.hex(p.progressTrack()));
        return m;
    }

    public static Color alpha(Color c, int a) {
        return new Color(c.getRed(), c.getGreen(), c.getBlue(), a);
    }
}
