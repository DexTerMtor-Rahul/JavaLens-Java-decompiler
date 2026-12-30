package com.javalens.fx.components;

import com.javalens.ui.common.icons.Glyph;
import com.javalens.ui.common.theme.DesignTokens;
import javafx.application.Platform;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.collections.FXCollections;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;
import javafx.css.PseudoClass;
import javafx.geometry.Orientation;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.DataFormat;
import javafx.scene.input.DragEvent;
import javafx.scene.input.Dragboard;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.shape.Rectangle;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Tabs of the editor and of the tool panels. They can be pinned, shown as a preview (italic), moved
 * by dragging, also into another strip, and laid out in one scrolling row or in several rows.
 */
public final class TabStrip extends Region {
    private static final PseudoClass SELECTED = PseudoClass.getPseudoClass("selected");
    private static final PseudoClass PREVIEW = PseudoClass.getPseudoClass("preview");
    private static final PseudoClass BEFORE = PseudoClass.getPseudoClass("drop-before");
    private static final PseudoClass AFTER = PseudoClass.getPseudoClass("drop-after");
    private static final PseudoClass UNFOCUSED = PseudoClass.getPseudoClass("unfocused-group");
    private static final DataFormat FORMAT = new DataFormat("application/x-javalens-tab");

    /** The tab being dragged and where it comes from; one drag at a time. */
    private static TabNode dragged;

    /**
     * What a tab stands for. The strip never looks at {@code content}.
     *
     * @param id     stays the same while the tab is open
     * @param detail tells two tabs with the same name apart, or null
     */
    public record Tab(Object id, Glyph glyph, String name, String detail, String tip, boolean pinned, boolean preview,
                      boolean closable, Object content) {
        public Tab withPinned(boolean p) {
            return new Tab(id, glyph, name, detail, tip, p, preview && !p, closable, content);
        }

        public Tab withDetail(String d) {
            return new Tab(id, glyph, name, d, tip, pinned, preview, closable, content);
        }

        /** An ordinary tab: it stays when another file is previewed. */
        public Tab kept() {
            return new Tab(id, glyph, name, detail, tip, pinned, false, closable, content);
        }
    }

    private final ObservableList<Tab> tabs = FXCollections.observableArrayList();
    private final ObjectProperty<Tab> selected = new SimpleObjectProperty<>();
    private final BooleanProperty wrap = new SimpleBooleanProperty();
    private final Map<Object, TabNode> nodes = new HashMap<>();
    private final Pane area = new Pane();
    private final HBox tools = new HBox();
    private final MenuButton all = Buttons.iconMenu("chevron-down", "All tabs", List.of());
    private final Rectangle clip = new Rectangle();
    private Consumer<Tab> onClose = tabs::remove;
    private Consumer<Tab> onMovedIn = t -> { };
    private Function<Tab, List<MenuItem>> menu = t -> List.of();
    private double scroll;
    private Object reveal;
    private int lastIndex;

    public TabStrip(String name) {
        getStyleClass().add("jl-tabs");
        setAccessibleRole(AccessibleRole.TAB_PANE);
        setAccessibleText(name);
        tools.getStyleClass().add("jl-tab-tools");
        tools.getChildren().add(all);
        area.setClip(clip);
        getChildren().addAll(area, tools);
        area.setManaged(false);
        tabs.addListener((ListChangeListener<Tab>) c -> rebuild());
        selected.addListener((o, was, now) -> {
            reveal = now == null ? null : now.id();
            refresh();
        });
        wrap.addListener(o -> requestLayout());
        // A strip that gets narrower, because the editor is split, keeps its selected tab in view.
        widthProperty().addListener(o -> reveal = selected.get() == null ? null : selected.get().id());
        // Beside the last tab: it goes to the end.
        setOnDragOver(e -> {
            if (dragged != null && e.getDragboard().hasContent(FORMAT)) {
                e.acceptTransferModes(TransferMode.MOVE);
                e.consume();
            }
        });
        setOnDragDropped(e -> {
            if (dragged != null) {
                takeDragged();
                e.setDropCompleted(true);
                e.consume();
            }
        });
        addEventHandler(ScrollEvent.SCROLL, e -> {
            scroll -= e.getDeltaY() + e.getDeltaX();
            requestLayout();
            e.consume();
        });
        all.setOnShowing(e -> all.getItems().setAll(tabs.stream().map(t -> Menus.item(t.glyph(), t.name(), () -> select(t.id()))).toList()));
        // An empty menu would not open at all.
        all.getItems().add(Menus.line());
    }

    public ObservableList<Tab> tabs() {
        return tabs;
    }

    public ObjectProperty<Tab> selectedProperty() {
        return selected;
    }

    /** Several rows instead of one that scrolls. */
    public BooleanProperty wrapProperty() {
        return wrap;
    }

    /** Buttons at the right end, after the list of all tabs. */
    public void setTools(List<? extends Node> list) {
        tools.getChildren().setAll(all);
        tools.getChildren().addAll(list);
    }

    /** Called instead of removing the tab, so the owner can clean up first. */
    public void setOnClose(Consumer<Tab> c) {
        onClose = c;
    }

    /** A tab was dragged here from another strip. */
    public void setOnMovedIn(Consumer<Tab> c) {
        onMovedIn = c;
    }

    public void setMenu(Function<Tab, List<MenuItem>> m) {
        menu = m;
    }

    /** The accent line is only on the group being worked in. */
    public void setGroupFocused(boolean f) {
        pseudoClassStateChanged(UNFOCUSED, !f);
    }

    public void select(Object id) {
        tabs.stream().filter(t -> t.id().equals(id)).findFirst().ifPresent(selected::set);
    }

    /** Pins a tab, behind the other pinned ones at the left, or lets it go to the first place after them. */
    public void pin(Object id, boolean on) {
        tabs.stream().filter(t -> t.id().equals(id) && t.pinned() != on).findFirst().ifPresent(t -> {
            List<Tab> now = new ArrayList<>(tabs);
            now.remove(t);
            now.add((int) now.stream().filter(Tab::pinned).count(), t.withPinned(on));
            tabs.setAll(now);
        });
    }

    /** True while a tab is dragged, from this strip or another. */
    public static boolean isDragging() {
        return dragged != null;
    }

    /** True while a tab of this strip is dragged. */
    public boolean isDraggingFromHere() {
        return dragged != null && dragged.strip() == this;
    }

    /** The tab being dragged was dropped beside the strip, for example on its editor: it comes to the end. */
    public void takeDragged() {
        if (dragged != null) {
            take(dragged, tabs.size());
        }
    }

    private void take(TabNode from, int at) {
        Tab moving = from.tab;
        TabStrip source = from.strip();
        if (source != this && tabs.stream().anyMatch(t -> t.id().equals(moving.id()))) {
            select(moving.id()); // it is open here as well, so one of the two is enough
            source.onClose.accept(moving);
            return;
        }
        List<Tab> now = new ArrayList<>(tabs);
        int to = Math.max(0, Math.min(now.size(), at));
        now.add(to, moving);
        if (source == this) {
            now.remove(now.indexOf(moving) == to ? now.lastIndexOf(moving) : now.indexOf(moving));
        }
        now.sort(Comparator.comparing(Tab::pinned).reversed()); // the pinned ones stay at the left
        tabs.setAll(now);
        selected.set(moving);
        if (source != this) {
            source.tabs.remove(moving);
            onMovedIn.accept(moving);
        }
    }

    /** Replaces a tab with a changed one (pinned, kept, renamed) in the same place. */
    public void update(Tab t) {
        for (int i = 0; i < tabs.size(); i++) {
            if (tabs.get(i).id().equals(t.id())) {
                boolean was = selected.get() != null && selected.get().id().equals(t.id());
                tabs.set(i, t);
                if (was) {
                    selected.set(t);
                }
                return;
            }
        }
    }

    private void rebuild() {
        nodes.keySet().removeIf(id -> tabs.stream().noneMatch(t -> t.id().equals(id)));
        for (Tab t : tabs) {
            nodes.computeIfAbsent(t.id(), id -> new TabNode()).show(t);
        }
        area.getChildren().setAll(tabs.stream().map(t -> (Node) nodes.get(t.id())).toList());
        Tab now = selected.get();
        // The tab as it is now: it may have been pinned or renamed.
        Tab same = now == null ? null : tabs.stream().filter(t -> t.id().equals(now.id())).findFirst().orElse(null);
        selected.set(same != null || tabs.isEmpty() ? same : tabs.get(Math.min(Math.max(0, lastIndex), tabs.size() - 1)));
        refresh();
    }

    private void refresh() {
        Tab now = selected.get();
        for (int i = 0; i < tabs.size(); i++) {
            Tab t = tabs.get(i);
            boolean on = now != null && now.id().equals(t.id());
            if (on) {
                lastIndex = i;
            }
            nodes.get(t.id()).setOn(on);
        }
        requestLayout();
    }

    // ------------------------------------------------------------------ layout

    @Override
    public Orientation getContentBias() {
        return wrap.get() ? Orientation.HORIZONTAL : null;
    }

    @Override
    protected double computePrefHeight(double width) {
        if (!wrap.get() || width <= 0) {
            return DesignTokens.BAR;
        }
        return DesignTokens.BAR * Math.max(1, rows(width - tools.prefWidth(-1), false));
    }

    @Override
    protected double computeMinHeight(double width) {
        return computePrefHeight(width);
    }

    @Override
    protected double computeMinWidth(double height) {
        return 80;
    }

    /** Lays the tabs out in rows; returns how many it took. */
    private int rows(double width, boolean place) {
        double x = 0;
        int row = 0;
        for (Tab t : tabs) {
            TabNode n = nodes.get(t.id());
            double w = Math.min(260, Math.ceil(n.prefWidth(-1)));
            if (x > 0 && x + w > width) {
                x = 0;
                row++;
            }
            if (place) {
                n.resizeRelocate(x, row * DesignTokens.BAR, Math.min(w, width), DesignTokens.BAR);
            }
            x += w;
        }
        return row + 1;
    }

    @Override
    protected void layoutChildren() {
        double w = getWidth();
        double h = getHeight();
        double tw = Math.ceil(tools.prefWidth(-1));
        double room = Math.max(0, w - tw);
        tools.resizeRelocate(room, 0, tw, DesignTokens.BAR - 1);
        area.resizeRelocate(0, 0, room, h);
        clip.setWidth(room);
        clip.setHeight(h);
        if (wrap.get()) {
            rows(room, true);
            all.setVisible(false);
            all.setManaged(false);
            return;
        }
        double total = 0;
        double from = 0;
        double to = 0;
        for (Tab t : tabs) {
            TabNode n = nodes.get(t.id());
            double tabWidth = Math.min(260, Math.ceil(n.prefWidth(-1)));
            if (t.id().equals(reveal)) {
                from = total;
                to = total + tabWidth;
            }
            total += tabWidth;
        }
        boolean more = total > room;
        if (all.isVisible() != more) {
            all.setVisible(more);
            all.setManaged(more);
            Platform.runLater(this::requestLayout);
        }
        if (reveal != null) {
            if (from < scroll) {
                scroll = from;
            } else if (to > scroll + room) {
                scroll = to - room;
            }
            reveal = null;
        }
        scroll = Math.max(0, Math.min(scroll, total - room));
        double x = -Math.round(scroll);
        for (Tab t : tabs) {
            TabNode n = nodes.get(t.id());
            double tabWidth = Math.min(260, Math.ceil(n.prefWidth(-1)));
            n.resizeRelocate(x, 0, tabWidth, DesignTokens.BAR);
            x += tabWidth;
        }
    }

    // ------------------------------------------------------------------ one tab

    private final class TabNode extends HBox {
        private final GlyphView glyph = new GlyphView();
        private final Label name = new Label();
        private final Label detail = new Label();
        private final Button end = Buttons.mark("close", "Close tab", this::end);
        private Tab tab;
        private boolean on;

        TabNode() {
            getStyleClass().add("jl-tab");
            setAccessibleRole(AccessibleRole.TAB_ITEM);
            name.getStyleClass().add("jl-tab-name");
            detail.getStyleClass().add("jl-tab-detail");
            name.setMinWidth(24);
            getChildren().addAll(glyph, name, detail, end);
            hoverProperty().addListener(o -> marks());
            addEventHandler(MouseEvent.MOUSE_PRESSED, e -> {
                if (e.getButton() == MouseButton.PRIMARY) {
                    selected.set(tab);
                    if (e.getClickCount() == 2 && tab.preview()) {
                        update(tab.kept());
                    }
                }
            });
            addEventHandler(MouseEvent.MOUSE_CLICKED, e -> {
                if (e.getButton() == MouseButton.MIDDLE && tab.closable()) {
                    onClose.accept(tab);
                }
            });
            addEventHandler(KeyEvent.KEY_PRESSED, this::keys);
            addEventHandler(ContextMenuEvent.CONTEXT_MENU_REQUESTED, e -> {
                List<MenuItem> items = menu.apply(tab);
                if (!items.isEmpty()) {
                    Menus.context(items).show(this, e.getScreenX(), e.getScreenY());
                    e.consume();
                }
            });
            drag();
        }

        void show(Tab t) {
            tab = t;
            glyph.show(t.glyph());
            glyph.setVisible(t.glyph() != null);
            glyph.setManaged(t.glyph() != null);
            name.setText(t.name());
            detail.setText(t.detail() == null ? "" : t.detail());
            detail.setManaged(t.detail() != null);
            detail.setVisible(t.detail() != null);
            end.setManaged(t.closable() || t.pinned());
            ((Icon) end.getGraphic()).show(t.pinned() ? "pin" : "close", Glyph.Tone.NORMAL);
            end.setAccessibleText(t.pinned() ? "Unpin tab" : "Close tab");
            Tips.set(end, t.pinned() ? "Unpin" : "Close");
            setAccessibleText(t.name() + (t.pinned() ? ", pinned" : "") + (t.preview() ? ", preview" : ""));
            pseudoClassStateChanged(PREVIEW, t.preview());
            Tips.set(name, t.tip());
            marks();
        }

        void setOn(boolean o) {
            on = o;
            pseudoClassStateChanged(SELECTED, o);
            setFocusTraversable(o);
            marks();
        }

        /** The close mark keeps its place but shows only where it can be meant. */
        private void marks() {
            end.setVisible(end.isManaged() && (on || isHover() || tab.pinned()));
        }

        private void end() {
            if (tab.pinned()) {
                pin(tab.id(), false);
            } else {
                onClose.accept(tab);
            }
        }

        private void keys(KeyEvent e) {
            int step = e.getCode() == KeyCode.RIGHT ? 1 : e.getCode() == KeyCode.LEFT ? -1 : 0;
            int next = tabs.indexOf(tab) + step;
            if (step != 0 && next >= 0 && next < tabs.size()) {
                selected.set(tabs.get(next));
                nodes.get(tabs.get(next).id()).requestFocus();
                e.consume();
            } else if (e.getCode() == KeyCode.DELETE && tab.closable()) {
                onClose.accept(tab);
                e.consume();
            }
        }

        TabStrip strip() {
            return TabStrip.this;
        }

        private void drag() {
            setOnDragDetected(e -> {
                dragged = this;
                Dragboard board = startDragAndDrop(TransferMode.MOVE);
                ClipboardContent c = new ClipboardContent();
                c.put(FORMAT, tab.name());
                board.setContent(c);
                board.setDragView(snapshot(null, null));
                e.consume();
            });
            setOnDragOver(e -> {
                if (dragged != null && dragged != this && e.getDragboard().hasContent(FORMAT)) {
                    e.acceptTransferModes(TransferMode.MOVE);
                    drop(e.getX() < getWidth() / 2, e.getX() >= getWidth() / 2);
                    e.consume();
                }
            });
            setOnDragExited(e -> drop(false, false));
            setOnDragDropped(this::dropped);
            setOnDragDone(e -> dragged = null);
        }

        private void drop(boolean before, boolean after) {
            pseudoClassStateChanged(BEFORE, before);
            pseudoClassStateChanged(AFTER, after);
        }

        private void dropped(DragEvent e) {
            if (dragged == null) {
                return;
            }
            take(dragged, tabs.indexOf(tab) + (e.getX() < getWidth() / 2 ? 0 : 1));
            e.setDropCompleted(true);
            e.consume();
        }
    }
}
