package com.javalens.fx.gallery;

import com.javalens.fx.components.Availability;
import com.javalens.fx.components.Buttons;
import com.javalens.fx.components.Cards;
import com.javalens.fx.components.Chips;
import com.javalens.fx.components.ChoiceBar;
import com.javalens.fx.components.Columns;
import com.javalens.fx.components.KeyField;
import com.javalens.fx.components.ThemePicture;
import com.javalens.ui.common.theme.ThemePalette;
import com.javalens.fx.components.Chooser;
import com.javalens.fx.components.Crumbs;
import com.javalens.fx.components.Dialog;
import com.javalens.fx.components.Fields;
import com.javalens.fx.components.Form;
import com.javalens.fx.components.GlyphView;
import com.javalens.fx.components.Icon;
import com.javalens.fx.components.InfoBar;
import com.javalens.fx.components.InfoCard;
import com.javalens.fx.components.Logo;
import com.javalens.fx.components.MenuStrip;
import com.javalens.fx.components.Menus;
import com.javalens.fx.components.MoreBar;
import com.javalens.fx.components.Overlay;
import com.javalens.fx.components.PanelHeader;
import com.javalens.fx.components.PictureView;
import com.javalens.fx.components.ProgressRow;
import com.javalens.fx.components.Prompt;
import com.javalens.fx.components.RowActions;
import com.javalens.fx.components.RowContent;
import com.javalens.fx.components.Rows;
import com.javalens.fx.components.SearchBox;
import com.javalens.fx.components.SearchField;
import com.javalens.fx.components.SplitBox;
import com.javalens.fx.components.StateView;
import com.javalens.fx.components.StatusBar;
import com.javalens.fx.components.TabStrip;
import com.javalens.fx.components.Texts;
import com.javalens.fx.components.Tone;
import com.javalens.fx.components.WindowButtons;
import com.javalens.fx.components.code.CodeView;
import com.javalens.fx.components.code.HexView;
import com.javalens.fx.theme.AppTheme;
import com.javalens.fx.theme.WindowFrame;
import com.javalens.index.Flags;
import com.javalens.index.SymbolKind;
import com.javalens.ui.common.icons.Glyph;
import com.javalens.ui.common.text.CodeDocument;
import com.javalens.ui.common.text.TextFinder;
import javafx.css.PseudoClass;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.image.Image;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Supplier;

/** The pages of the gallery. States that need a pointer or the keyboard are switched on by hand. */
final class Pages {
    private static final Runnable NOTHING = () -> { };
    private static final String[] STATES = {"Normal", "Hover", "Pressed", "Focus", "Unavailable"};

    private final Overlay overlay;

    Pages(Overlay overlay) {
        this.overlay = overlay;
    }

    Map<String, Supplier<Node>> all() {
        Map<String, Supplier<Node>> p = new LinkedHashMap<>();
        p.put("Buttons", this::buttons);
        p.put("Fields and forms", this::fields);
        p.put("Lists and trees", this::lists);
        p.put("Tabs and headers", this::tabs);
        p.put("Menus and popups", this::menus);
        p.put("Messages", this::messages);
        p.put("Code", this::code);
        p.put("Files", this::files);
        return p;
    }

    // ------------------------------------------------------------------ helpers

    private static Node block(String title, Node... content) {
        VBox box = new VBox(8, Texts.section(title));
        box.getChildren().addAll(content);
        return box;
    }

    private static VBox page(Node... blocks) {
        VBox v = new VBox(24, blocks);
        v.setPadding(new Insets(24));
        return v;
    }

    private static HBox row(Node... n) {
        HBox h = new HBox(12, n);
        h.setAlignment(Pos.CENTER_LEFT);
        return h;
    }

    /** Two columns that share the width. */
    private static HBox columns(Node left, Node right) {
        HBox h = new HBox(24, left, right);
        for (Node n : h.getChildren()) {
            HBox.setHgrow(n, Priority.ALWAYS);
            ((Region) n).setPrefWidth(100);
        }
        return h;
    }

    private static <N extends Node> N state(N n, String... names) {
        for (String s : names) {
            n.pseudoClassStateChanged(PseudoClass.getPseudoClass(s), true);
        }
        return n;
    }

    /** One line per kind, one column per state. */
    private static GridPane states(Map<String, Supplier<? extends Node>> kinds) {
        GridPane g = new GridPane();
        g.setHgap(24);
        g.setVgap(12);
        for (int c = 0; c < STATES.length; c++) {
            g.add(Texts.caption(STATES[c]), c + 1, 0);
        }
        int r = 1;
        for (Map.Entry<String, Supplier<? extends Node>> k : kinds.entrySet()) {
            g.add(Texts.caption(k.getKey()), 0, r);
            for (int c = 0; c < STATES.length; c++) {
                Node n = k.getValue().get();
                switch (c) {
                    case 1 -> state(n, "hover");
                    case 2 -> state(n, "hover", "armed");
                    case 3 -> state(n, "focused", "focus-visible");
                    case 4 -> Availability.set((javafx.scene.control.ButtonBase) n, "Open a class first");
                    default -> { }
                }
                g.add(n, c + 1, r);
            }
            r++;
        }
        return g;
    }

    private static Region framed(Region n, double width, double height) {
        n.setPrefSize(width, height);
        n.setMinHeight(height);
        n.getStyleClass().add("jl-panel");
        return n;
    }

    // ------------------------------------------------------------------ pages

    private Node buttons() {
        Map<String, Supplier<? extends Node>> kinds = new LinkedHashMap<>();
        kinds.put("Primary", () -> Buttons.primary("Export sources", NOTHING));
        kinds.put("Normal", () -> Buttons.normal("Choose folder", "folder", NOTHING));
        kinds.put("Quiet", () -> Buttons.quiet("Collapse all", "collapse", NOTHING));
        kinds.put("Danger", () -> Buttons.danger("Clear caches", NOTHING));
        kinds.put("Link", () -> Buttons.link("Switch engine", NOTHING));
        kinds.put("Icon", () -> Buttons.icon("refresh", "Reload", "F5", NOTHING));
        kinds.put("Icon toggle", () -> {
            ToggleButton b = Buttons.toggle("pin", "Always select the open file", null);
            b.setSelected(true);
            return b;
        });
        kinds.put("Drop-down", () -> Buttons.dropDown("Vineflower", "engine", "Decompiler engine", engines()));
        kinds.put("Icon menu", () -> Buttons.iconMenu("ellipsis", "More actions", engines()));

        ChoiceBar<String> views = ChoiceBar.segments("View of the class");
        views.add("source", "Source").add("bytecode", "Bytecode").add("hex", "Hex");
        ChoiceBar<String> hierarchy = ChoiceBar.segments("Hierarchy");
        hierarchy.add("type", "Type", Glyph.icon("hierarchy"), null).add("callers", "Callers", Glyph.icon("calls"), null)
                .add("callees", "Callees", Glyph.icon("calls"), null);
        hierarchy.setValue("callers");
        state(hierarchy.button("callers"), "focus-visible");

        ChoiceBar<String> kindsBar = ChoiceBar.kinds("What to search for");
        kindsBar.add("all", "All").add("types", "Types").add("members", "Members").add("strings", "Strings").add("code", "Code")
                .add("refs", "References").add("files", "Files").add("byte", "Bytecode");
        kindsBar.setCount("all", 12_345);
        kindsBar.setCount("types", 4);
        kindsBar.setCount("members", 28);
        kindsBar.setCount("strings", 62);
        kindsBar.setCount("code", 62);
        kindsBar.setCount("files", 0);
        kindsBar.setValue("code");
        state(kindsBar.button("types"), "hover");
        Availability.set(kindsBar.button("byte"), "Bytecode search needs an index; it is still being built");

        FlowPane icons = new FlowPane(16, 12);
        for (String i : List.of("open", "folder", "search", "history", "structure", "hierarchy", "bookmark", "compare", "shield-alert",
                "strings", "copy", "export", "split", "settings", "globe", "jar", "file-code", "file-cog", "file-text", "file-image", "file-key")) {
            icons.getChildren().add(new Icon(i));
        }
        HBox tones = row();
        for (Glyph.Tone t : Glyph.Tone.values()) {
            if (t != Glyph.Tone.ON_ACCENT) {
                tones.getChildren().add(new Icon("info", t));
            }
        }
        HBox badges = row();
        for (SymbolKind k : SymbolKind.values()) {
            badges.getChildren().add(new GlyphView(Glyph.of(k)));
        }
        badges.getChildren().add(new GlyphView(Glyph.of(SymbolKind.CLASS, Flags.ABSTRACT)));

        return page(block("Buttons in every state", states(kinds)),
                columns((Region) block("One of a few views", row(views), row(hierarchy)), (Region) block("Kinds with counts", kindsBar)),
                columns((Region) block("Icons and tones", icons, tones), (Region) block("Kind badges", badges)),
                block("Text", row(Texts.page("Page 20"), Texts.dialog("Dialog 16"), Texts.title("Title 14"), Texts.strong("Strong 13"),
                        Texts.body("Body 13"), Texts.muted("Muted 13"), Texts.caption("Caption 12"), Texts.section("Section 13"), Texts.code("code 13"))));
    }

    private static List<MenuItem> engines() {
        ToggleGroup g = new ToggleGroup();
        return List.of(Menus.choice("Vineflower", true, g, NOTHING), Menus.choice("CFR", false, g, NOTHING),
                Menus.choice("Procyon", false, g, NOTHING), Menus.choice("Bytecode", false, g, NOTHING));
    }

    private Node fields() {
        SearchField empty = new SearchField("Search", "Search in FCUBS.ear", SearchField.Match.values());
        SearchField typed = new SearchField("Search", "Search", SearchField.Match.values());
        typed.setText("MESSAGE_GENERATE_Q");
        typed.matching(SearchField.Match.CASE).set(true);
        SearchField focused = new SearchField("Search", "Search", SearchField.Match.CASE, SearchField.Match.WORD, SearchField.Match.REGEX);
        focused.setText("order");
        state(focused, "focused");
        SearchField wrong = new SearchField("Search", "Search", SearchField.Match.REGEX);
        wrong.setText("order(");
        wrong.matching(SearchField.Match.REGEX).set(true);
        wrong.setInvalid("The bracket after \"order\" is never closed");
        SearchField filter = SearchField.filter("Filter members", "Filter members");
        VBox searches = new VBox(12, empty, typed, focused, wrong, Texts.fault("The bracket after \"order\" is never closed"), filter);

        var plain = Fields.text("Repository", "https://repo1.maven.org/maven2");
        var focus = Fields.text("Repository", "Focused");
        state(focus, "focused");
        var off = Fields.text("Repository", "Disabled");
        off.setDisable(true);
        var check = Fields.check("Include libraries", true, b -> { });
        var check2 = state(Fields.check("Whole words", false, b -> { }), "focus-visible");
        var check3 = Fields.check("Unavailable", false, b -> { });
        check3.setDisable(true);
        VBox others = new VBox(12, plain, focus, off, row(check, check2, check3),
                row(Fields.choice("Engine", List.of("Vineflower", "CFR", "Procyon"), "Vineflower", s -> s, s -> { }),
                        state(Fields.choice("Engine", List.of("CFR"), "CFR", s -> s, s -> { }), "focus-visible"),
                        Fields.number("Font size", 8, 40, 13, 1, "px", v -> { })),
                row(Fields.onOff("On", true, b -> { }), Fields.onOff("Off", false, b -> { }),
                        state(Fields.onOff("Focus", true, b -> { }), "focus-visible"), Fields.onOff("Off", false, b -> { })));

        Form form = new Form()
                .section("Code")
                .row("Font size", "Used in the editor, in search results and in previews.", Fields.number("Font size", 8, 40, 13, 1, "px", v -> { }))
                .row("Fold imports when a class opens", "Takes effect on the next class you open.", Fields.onOff("Fold imports", true, b -> { }))
                .row("Line numbers", null, Fields.choice("Line numbers", List.of("Both", "Decompiled", "Original"), "Both", s -> s, s -> { }))
                .section("Decompiler")
                .row("Default engine", "For new tabs. Change the engine of an open class in its header.",
                        Fields.choice("Default engine", List.of("Vineflower", "CFR"), "Vineflower", s -> s, s -> { }))
                .row("Clear caches", "Decompiled sources and indexes are built again when they are needed.", Buttons.danger("Clear 1.2 GB", NOTHING));
        state(form.getChildren().get(1), "hover");

        ChoiceBar<ThemePalette> themes = ChoiceBar.pictures("Theme");
        for (ThemePalette p : ThemePalette.ALL) {
            themes.add(p, new ThemePicture(p), p.name());
        }
        themes.setValue(ThemePalette.DEFAULT);
        Form more = new Form().section("Theme").wide("Theme", themes)
                .row("Repository", null, Fields.text("Repository", "https://repo1.maven.org/maven2"))
                .note("A note says more about the setting above it, over the whole width.")
                .wide("Only packages", Fields.area("Only packages", "com.acme\norg.example", 3));
        VBox keys = new VBox(12, new KeyField("New key"), state(new KeyField("New key"), "focused"));

        return page(columns((Region) block("Search and filter", searches), (Region) block("Other fields", others)), block("Settings", form),
                columns((Region) block("Pictures, notes and wide controls", more), (Region) block("A key to press", keys)));
    }

    private Node lists() {
        List<RowContent> found = new ArrayList<>(List.of(
                RowContent.of(Glyph.of(SymbolKind.CLASS), "OrderService").detail("com.acme.shop.order").count(3),
                RowContent.of(Glyph.of(SymbolKind.INTERFACE), "OrderRepository").detail("com.acme.shop.order").count(12),
                RowContent.of(Glyph.of(SymbolKind.METHOD), "place(Order, Customer)").marked(List.of(new RowContent.Range(0, 5))).detail("OrderService"),
                RowContent.of(Glyph.of(SymbolKind.FIELD), "MESSAGE_GENERATE_Q").detail("String in com.ofss.fcubs.messaging.common.constants.MessagingQueueNames"),
                RowContent.of(Glyph.ofFile("WEB-INF/web.xml"), "web.xml").detail("shop.war › WEB-INF"),
                RowContent.of(Glyph.of(SymbolKind.STRING), "jms/MESSAGE_GENERATE_Q").count(1_204)));
        ListView<RowContent> list = Rows.list("Results", c -> c, new RowActions<RowContent>().menu(s -> contextItems()));
        list.getItems().setAll(found);
        list.getSelectionModel().select(1);
        framed(list, 100, 180);
        state(list, "focused");
        ListView<RowContent> away = Rows.list("Results", c -> c, new RowActions<>());
        away.getItems().setAll(found.subList(0, 3));
        away.getSelectionModel().select(0);
        framed(away, 100, 96);
        ListView<RowContent> keyboard = Rows.list("Results", c -> c, new RowActions<>());
        keyboard.getItems().setAll(found.subList(2, 5));
        keyboard.getSelectionModel().select(1);
        framed(keyboard, 100, 96);
        state(keyboard, "focused", "focus-visible");

        TreeView<RowContent> tree = Rows.tree("Matches", c -> c, new RowActions<RowContent>().menu(s -> contextItems()));
        TreeItem<RowContent> jar = node(RowContent.of(Glyph.icon("jar"), "PMAchDebitIn.jar").count(3));
        TreeItem<RowContent> type = node(RowContent.of(Glyph.of(SymbolKind.CLASS), "ACHDebitInDispatchEJBBean").detail("com.ofss.fcubs.ach").count(2));
        type.getChildren().addAll(List.of(
                new TreeItem<>(RowContent.code(1590, "public void dispatch(TextMessage m) throws JMSException {", List.of())),
                new TreeItem<>(RowContent.code(1591, "writeToJMSQ(\"jms/MESSAGE_GENERATE_Q\", m.getText());", List.of(new RowContent.Range(17, 35))))));
        jar.getChildren().addAll(List.of(type,
                node(RowContent.of(Glyph.of(SymbolKind.CLASS, Flags.ABSTRACT), "AbstractQueueWriter").detail("com.ofss.fcubs.ach.common.messaging.queue.writers").count(1))));
        TreeItem<RowContent> second = node(RowContent.of(Glyph.icon("jar"), "FCJNeoWeb.war").count(59));
        second.getChildren().add(new TreeItem<>(RowContent.note("recursive")));
        tree.getRoot().getChildren().addAll(List.of(jar, second));
        tree.getSelectionModel().select(3);
        framed(tree, 100, 264);
        state(tree, "focused");

        return page(columns((Region) block("List in focus", list), (Region) block("Tree with code rows", tree, new MoreBar(5_000, 12_345, NOTHING))),
                columns((Region) block("Focus is elsewhere", away), (Region) block("Moved with the keyboard", keyboard)));
    }

    private static TreeItem<RowContent> node(RowContent c) {
        TreeItem<RowContent> i = new TreeItem<>(c);
        i.setExpanded(true);
        return i;
    }

    private Node tabs() {
        TabStrip editor = new TabStrip("Open files");
        Glyph c = Glyph.of(SymbolKind.CLASS);
        editor.tabs().addAll(List.of(
                new TabStrip.Tab(1, c, "OrderService", null, "shop.war › com.acme.shop.order.OrderService", true, false, true, null),
                new TabStrip.Tab(2, c, "Order", "order", "com.acme.shop.order.Order", false, false, true, null),
                new TabStrip.Tab(3, c, "Order", "legacy", "com.acme.shop.legacy.Order", false, false, true, null),
                new TabStrip.Tab(4, Glyph.ofFile("web.xml"), "web.xml", null, "WEB-INF/web.xml", false, false, true, null),
                new TabStrip.Tab(5, Glyph.of(SymbolKind.INTERFACE), "OrderRepository", null, "Preview", false, true, true, null)));
        editor.select(2);
        editor.setMenu(t -> List.of(Menus.item((String) null, "Close", "Ctrl+F4", NOTHING), Menus.item("pin", "Pin", null, NOTHING)));
        editor.setTools(List.of(Buttons.icon("split", "Split right", "Ctrl+\\", NOTHING)));
        TabStrip crowded = new TabStrip("Many files");
        TabStrip wrapped = new TabStrip("Many files in rows");
        wrapped.wrapProperty().set(true);
        for (int i = 0; i < 14; i++) {
            TabStrip.Tab t = new TabStrip.Tab(i, c, "PaymentHandler" + (i + 1), null, null, i == 0, false, true, null);
            crowded.tabs().add(t);
            wrapped.tabs().add(t);
        }
        crowded.select(9);
        wrapped.select(9);
        wrapped.setGroupFocused(false);
        TabStrip panel = new TabStrip("Bottom panel");
        panel.tabs().addAll(List.of(new TabStrip.Tab("s", Glyph.icon("search"), "Search", null, null, false, false, false, null),
                new TabStrip.Tab("t", Glyph.icon("list"), "Stack traces", null, null, false, false, false, null),
                new TabStrip.Tab("l", Glyph.icon("log"), "Log", null, null, false, false, false, null)));
        panel.setTools(List.of(Buttons.icon("expand", "Maximise", null, NOTHING), Buttons.icon("hide", "Hide", "Shift+Esc", NOTHING)));

        PanelHeader header = new PanelHeader("Project", List.of(Buttons.icon("pin", "Always select the open file", NOTHING),
                Buttons.icon("collapse", "Collapse all", NOTHING)), engines(), NOTHING);
        PanelHeader counted = new PanelHeader("Find usages", List.of(), engines(), NOTHING);
        counted.setCount("62 matches in 46 files · 1.2 s");
        VBox headers = new VBox(framed(header, 100, 36), framed(counted, 100, 36));

        List<Crumbs.Crumb> path = List.of(new Crumbs.Crumb("FCUBS.ear", Glyph.icon("jar"), NOTHING), new Crumbs.Crumb("PMAchDebitIn.jar", null, NOTHING),
                new Crumbs.Crumb("com.ofss.fcubs.ach", null, NOTHING), new Crumbs.Crumb("ACHDebitInDispatchEJBBean", c, NOTHING),
                new Crumbs.Crumb("dispatch", Glyph.of(SymbolKind.METHOD), NOTHING));
        Crumbs wide = new Crumbs();
        wide.show(path);
        Crumbs narrow = new Crumbs();
        narrow.show(path);
        narrow.setMaxWidth(420);

        StatusBar status = new StatusBar();
        status.addLeft(StatusBar.message("Decompiled OrderService in 84 ms"));
        ProgressRow task = new ProgressRow("Indexing FCUBS.ear", NOTHING);
        task.set(0.4, "40%");
        status.addLeft(task);
        status.addRight(StatusBar.Segment.action("Ln 42:7", "Go to line", NOTHING));
        status.addRight(StatusBar.Segment.text("89,261 classes", "In all open archives"));
        StatusBar.Segment hidden = StatusBar.Segment.text("Java 21", "Compiled for this version");
        hidden.setText("");
        status.addRight(hidden);
        status.addRight(StatusBar.Segment.menu("Vineflower", "Decompiler engine", engines()));
        status.addRight(StatusBar.Segment.action("158 MB", "Memory report", NOTHING));

        StackPane a = new StackPane(Texts.muted("Drag the line, or use the arrow keys on it"));
        StackPane b = new StackPane(Texts.muted("Double-click puts it back"));
        SplitBox split = new SplitBox("sample", Orientation.HORIZONTAL, a, b, true, 360, 120);
        framed(split, 100, 96);
        state(split.getChildrenUnmodifiable().get(3), "hover");

        Columns three = new Columns();
        three.show(List.of(new StackPane(Texts.muted("Vineflower")), new StackPane(Texts.muted("CFR")), new StackPane(Texts.muted("Procyon"))));
        framed(three, 100, 64);

        return page(block("Editor tabs: pinned, two with the same name, preview", editor), block("More tabs than fit", crowded),
                block("In several rows, in the group that is not being worked in", wrapped), block("Panel tabs", panel),
                columns((Region) block("Panel headers", headers), (Region) block("Breadcrumbs without room", narrow)),
                block("Breadcrumbs", wide), block("Status bar", status), block("Splitter", split), block("Areas of the same width", three));
    }

    private static List<MenuItem> contextItems() {
        return List.of(Menus.section("Go to"), Menus.item("external", "Open", "Enter", NOTHING), Menus.item("split", "Open beside", "Ctrl+Enter", NOTHING),
                Menus.item("usages", "Find usages", "Alt+F7", NOTHING),
                Menus.unavailable(Menus.item("hierarchy", "Type hierarchy", "Ctrl+H", NOTHING), "Only for classes and interfaces"),
                Menus.line(), Menus.section("Copy"), Menus.item("copy", "Copy name", "Ctrl+C", NOTHING),
                Menus.sub(null, "Copy as", List.of(Menus.item((String) null, "Qualified name", "Ctrl+Alt+C", NOTHING), Menus.item((String) null, "Path", null, NOTHING))));
    }

    private Node menus() {
        SearchBox search = new SearchBox("Shift Shift", "Quick search", NOTHING);
        search.setPlace("order-service.ear");
        search.setPrefWidth(420);
        WindowButtons window = new WindowButtons(p -> { });
        window.setMaximized(true);
        WindowButtons close = new WindowButtons(p -> { });
        close.mouse(WindowFrame.Part.CLOSE, false);
        SearchBox small = new SearchBox("Shift Shift", "Quick search", NOTHING);
        small.setPlace("order-service.ear");
        small.setPrefWidth(200);
        var target = Buttons.normal("Right-click or press Menu here", NOTHING);
        target.setOnContextMenuRequested(e -> Menus.context(contextItems()).show(target, e.getScreenX(), e.getScreenY()));
        target.setId("context-target");

        List<RowContent> recent = List.of(
                RowContent.of(Glyph.of(SymbolKind.CLASS), "OrderService").detail("com.acme.shop.order").marked(List.of(new RowContent.Range(0, 5))),
                RowContent.of(Glyph.of(SymbolKind.INTERFACE), "OrderRepository").detail("com.acme.shop.order").marked(List.of(new RowContent.Range(0, 5))),
                RowContent.of(Glyph.of(SymbolKind.METHOD), "placeOrder(Customer)").detail("com.acme.shop.order.OrderService").marked(List.of(new RowContent.Range(5, 10))),
                RowContent.of(Glyph.icon("search"), "Search everywhere for \"order\"").detail("Shift+Enter"));
        Chooser<RowContent> chooser = chooser(recent);
        Chooser<RowContent> none = chooser(List.of());

        InfoCard card = new InfoCard("public void place(Order order, Customer customer)\n    throws PaymentException",
                List.of("com.acme.shop.order.OrderService · shop.war", "Overrides OrderHandler.place · 3 usages"),
                List.of(Buttons.link("Go to declaration", NOTHING), Buttons.link("Find usages", NOTHING)));
        card.getStyleClass().add("jl-popup");
        card.setMaxWidth(Region.USE_PREF_SIZE);

        FlowPane keys = new FlowPane(16, 8, Chips.keys("Ctrl+Shift+F"), Chips.keys("Shift Shift"), Chips.keys("Alt+F7"), Chips.keys("Ctrl+Plus"));
        FlowPane chips = new FlowPane(8, 8, Chips.chip("Whole EAR"), Chips.chip("3,204 classes", Tone.INFO), Chips.chip("Compiles", Tone.SUCCESS),
                Chips.chip("2 warnings", Tone.WARNING), Chips.chip("5 errors", Tone.DANGER));

        return page(block("Title bar", row(Logo.icon(), menuStrip(600), search, window)), block("Title bar without room, mouse over Close", row(Logo.icon(), menuStrip(170), small, close)),
                block("Context menu", row(target)),
                columns((Region) block("Quick search", chooser), (Region) block("Nothing found", none)),
                columns((Region) block("Quick info", card), (Region) block("Keys and chips", keys, chips)));
    }

    /** As in the title bar, which gives the menus the room it has for them. */
    private Node menuStrip(double room) {
        MenuStrip menus = new MenuStrip(List.of("File", "Edit", "View", "Navigate", "Search", "Tools", "Help"), title -> contextItems());
        StackPane place = new StackPane(menus) {
            @Override
            protected void layoutChildren() {
                menus.fit(room);
                super.layoutChildren();
            }
        };
        place.setMaxWidth(Region.USE_PREF_SIZE);
        return place;
    }

    private static Chooser<RowContent> chooser(List<RowContent> rows) {
        Chooser<RowContent> c = new Chooser<>("Quick search", "Class, member, file, text or > command", s -> rows, r -> r,
                "No class, member or file has this name.", r -> true, r -> true);
        c.setMaxWidth(Region.USE_PREF_SIZE);
        c.setPrefWidth(480);
        return c;
    }

    private Node messages() {
        VBox bars = new VBox(8,
                new InfoBar(Tone.INFO, "This class was decompiled with Vineflower.", List.of(Buttons.link("Switch engine", NOTHING),
                        Buttons.link("Compare engines", NOTHING)), NOTHING),
                new InfoBar(Tone.SUCCESS, "Showing the original source from shop-1.4-sources.jar.", List.of(Buttons.link("Show decompiled", NOTHING)), NOTHING),
                new InfoBar(Tone.WARNING, "Vineflower needed more than 5 s, so CFR was used for this class.", List.of(Buttons.link("Try Vineflower again", NOTHING)), NOTHING),
                new InfoBar(Tone.DANGER, "No engine could decompile this class. Its bytecode is shown.", List.of(Buttons.link("Try again", NOTHING), Buttons.link("Details", NOTHING)), null));

        VBox toasts = new VBox(8,
                Overlay.toastNode(Tone.SUCCESS, "Exported 3,204 classes to D:\\export\\shop", "Show in Explorer", NOTHING, n -> { }),
                Overlay.toastNode(Tone.INFO, "Removed 12 bookmarks", "Undo", NOTHING, n -> { }),
                Overlay.toastNode(Tone.DANGER, "shop.war could not be opened: the file is not a complete archive.", "Details", NOTHING, n -> { }));
        for (Node t : toasts.getChildren()) {
            ((Region) t).setMaxWidth(Region.USE_PREF_SIZE);
        }

        Dialog ask = new Dialog("Replace the files in D:\\export\\shop?", Texts.wrapped(Texts.body(
                "The folder has 212 files. Files with the same name are replaced and can't be brought back.")))
                .cancel("Cancel").danger("Replace files", NOTHING);
        Dialog ok = new Dialog("Export sources", new Form().row("Build files", "So the sources open in an IDE.",
                Fields.choice("Build files", List.of("Gradle", "Maven", "None"), "Gradle", s -> s, s -> { }))).cancel("Cancel").primary("Export", NOTHING);
        ask.setMaxWidth(420);
        ok.setMaxWidth(420);

        HBox states = new HBox(12, framed((Region) StateView.empty("bookmark", "No bookmarks yet. Click beside a line number to add one.", null, NOTHING), 100, 160),
                framed((Region) StateView.empty("search", "Nothing found for \"MESAGE\" in Code.", "Search in Strings", NOTHING), 100, 160),
                framed((Region) StateView.loading("Reading 3,204 classes…", NOTHING), 100, 160),
                framed((Region) StateView.error("The index file can't be read: access is denied.", NOTHING), 100, 160));
        states.getChildren().forEach(n -> HBox.setHgrow(n, Priority.ALWAYS));

        HBox cards = new HBox(12, Cards.action("open", "Open file", "EAR, WAR, JAR, ZIP or class", "Ctrl+O", NOTHING),
                Cards.action("folder", "Open folder", "With every archive in it", null, NOTHING),
                state(Cards.action("globe", "Browse JDK", "Classes of the Java runtime", null, NOTHING), "focus-visible"));
        cards.getChildren().forEach(n -> HBox.setHgrow(n, Priority.ALWAYS));
        Region ready = Cards.dropZone("Let go to open", f -> { });
        state(ready, "drop-ready");

        ProgressRow known = new ProgressRow("Exporting sources", NOTHING);
        known.set(0.4, "1,204 of 3,010 classes");
        ProgressRow unknown = new ProgressRow("Reading FCUBS.ear", NOTHING);

        return page(block("Info bars", bars), block("Empty, nothing found, loading, failed", states),
                columns((Region) block("Dialogs", ask, ok), (Region) block("Toasts", toasts, row(
                        Buttons.normal("Show a toast", () -> overlay.toast(Tone.SUCCESS, "Exported 3,204 classes", "Show in Explorer", NOTHING)),
                        Buttons.normal("Show a dialog", () -> overlay.show(new Dialog("Rebuild the indexes?", Texts.body("This takes about a minute.")).cancel("Cancel").primary("Rebuild", NOTHING)))),
                        known, unknown)),
                block("Cards", cards, columns(Cards.dropZone("Or drop files anywhere in this window", f -> { }), ready)));
    }

    private Node code() {
        CodeView view = new CodeView(AppTheme.codeColors(AppTheme.palette()));
        AppTheme.follow(view, v -> v.setColors(AppTheme.codeColors(AppTheme.palette())));
        int[] original = new int[SAMPLE.split("\n").length];
        for (int i = 0; i < original.length; i++) {
            original[i] = i % 4 == 1 ? 0 : 20 + i;
        }
        view.setDocument(CodeDocument.java(SAMPLE, original));
        view.setHints(List.of(new CodeView.Hint(12, "Overrides OrderHandler.place · 3 usages"), new CodeView.Hint(28, "no usages")));
        BitSet marks = new BitSet();
        marks.set(16);
        marks.set(30);
        view.setBookmarks(marks);
        view.setOnBookmark(l -> {
            marks.flip(l);
            view.setBookmarks(marks);
        });
        view.setPrefHeight(560);
        view.setMinHeight(560);
        return page(block("Editor: bookmarks, original and decompiled line numbers, folds, hints, markers", view));
    }

    private Node files() {
        HexView hex = new HexView(AppTheme.codeColors(AppTheme.palette()));
        AppTheme.follow(hex, h -> h.setColors(AppTheme.codeColors(AppTheme.palette())));
        byte[] bytes = SAMPLE.getBytes(StandardCharsets.UTF_8);
        hex.setData(bytes);
        hex.select(8, 21);
        hex.setMatches(TextFinder.find(new String(bytes, StandardCharsets.ISO_8859_1), new TextFinder.Query("order", false, false, false), () -> false), 1);

        Function<String, Prompt.Reply> line = s -> s.matches("[0-9]{1,3}") ? new Prompt.Reply("Enter goes to line " + s, true)
                : new Prompt.Reply("The file has 312 lines", false);
        Prompt fits = new Prompt("Go to line", "42", line, s -> { }, NOTHING);
        Prompt wrong = new Prompt("Go to line", "4200", line, s -> { }, NOTHING);

        StateView failed = new StateView(new StackPane());
        failed.showError("No engine can decompile this class. The file may be damaged.",
                List.of("Vineflower: the constant pool ends too early", "CFR: the class file is cut off after 412 bytes"), NOTHING,
                List.of(Buttons.normal("Show bytes", NOTHING)));

        Image logo = new Image(Logo.class.getResource("/com/javalens/ui/branding/png/icon-128.png").toExternalForm());
        return page(block("Bytes: selection, matches", framed(hex, 400, 240)),
                columns((Region) block("Picture: the squares show where it is transparent", framed(new PictureView("Logo", logo), 300, 240)),
                        (Region) block("A class that can't be shown", framed(failed, 300, 240))),
                block("Prompt that fits and one that doesn't", row(fits, wrong)));
    }

    private static final String SAMPLE = """
            package com.acme.shop.order;

            import com.acme.shop.customer.Customer;
            import java.util.List;
            import javax.ejb.Stateless;

            /** Places orders and tells the warehouse. */
            @Stateless
            public class OrderService implements OrderHandler {
                private static final int MAX_LINES = 500;
                private final OrderRepository repository;

                @Override
                public Receipt place(Order order, Customer customer) throws PaymentException {
                    if (order.lines().size() > MAX_LINES) {
                        // Large orders go to the back office.
                        throw new IllegalArgumentException("Too many lines: " + order.lines().size());
                    }
                    for (OrderLine line : order.lines()) {
                        if (!repository.inStock(line.article(), line.amount())) {
                            return Receipt.rejected(order, "Not in stock: " + line.article());
                        }
                    }
                    long id = repository.save(order, customer.id());
                    queue.send("jms/ORDER_PLACED_Q", String.valueOf(id));
                    return Receipt.accepted(order, id);
                }

                public List<Order> open(Customer customer) {
                    return repository.find(customer.id(), Status.OPEN);
                }

                private enum Status {
                    OPEN,
                    SHIPPED,
                    CANCELLED
                }

                public double total(Order order) {
                    double sum = 0.0;
                    for (OrderLine line : order.lines()) {
                        sum += line.price() * line.amount();
                    }
                    return Math.round(sum * 100.0) / 100.0;
                }
            }
            """;
}
