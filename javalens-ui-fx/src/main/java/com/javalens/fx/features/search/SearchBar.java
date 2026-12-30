package com.javalens.fx.features.search;

import com.javalens.api.vfs.Archive;
import com.javalens.api.vfs.Entry;
import com.javalens.fx.components.Buttons;
import com.javalens.fx.components.ChoiceBar;
import com.javalens.fx.components.Fields;
import com.javalens.fx.components.Menus;
import com.javalens.fx.components.SearchField;
import com.javalens.fx.components.SearchField.Match;
import com.javalens.fx.workbench.Editor;
import com.javalens.fx.workbench.EditorArea;
import com.javalens.index.query.ConstantPoolSearch;
import com.javalens.ui.common.search.Prefixes;
import com.javalens.ui.common.search.SearchKind;
import com.javalens.ui.common.search.SearchRequest;
import com.javalens.ui.common.search.SearchScope;
import javafx.scene.control.CheckBox;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The question: a text and how to match it, the chips for the kinds of results, and where to look.
 * The search panel and quick search arrange these controls in their own way.
 */
final class SearchBar {
    private static final Map<ConstantPoolSearch.Kind, String> NAMES = new LinkedHashMap<>();
    private static final int ROOTS = 15;

    static {
        NAMES.put(ConstantPoolSearch.Kind.TYPE, "Types");
        NAMES.put(ConstantPoolSearch.Kind.CONSTRUCTOR, "Constructors");
        NAMES.put(ConstantPoolSearch.Kind.METHOD, "Methods");
        NAMES.put(ConstantPoolSearch.Kind.FIELD, "Fields");
        NAMES.put(ConstantPoolSearch.Kind.STRING, "Strings");
    }

    final SearchField field;
    final ChoiceBar<SearchKind> kinds = ChoiceBar.kinds("Kind of result");
    final MenuButton scope;
    final CheckBox libraries;
    /** What References looks for; only shown for that chip. */
    final MenuButton names;
    private final Desk desk;
    private final Runnable changed;
    private final Runnable filters = this::filtersChanged;
    private SearchRequest request;
    /** The controls are being set, not used. */
    private boolean filling;
    private boolean narrow;

    /** @param changed the question is another one now */
    SearchBar(Desk desk, String name, String prompt, Runnable changed) {
        this.desk = desk;
        this.changed = changed;
        request = desk.start();
        field = new SearchField(name, prompt, Match.CASE, Match.WORD, Match.REGEX, Match.ANY_WORD);
        for (SearchKind k : SearchKind.values()) {
            kinds.add(k, k.label());
        }
        scope = Buttons.dropDown(desk.scope().label(), "filter", "Where to search", this::scopes);
        scope.getStyleClass().add("jl-search-scope");
        names = Buttons.dropDown(names(request), null, "Which names to search for", this::nameItems);
        libraries = Fields.check("Include libraries", desk.settings.includeLibrariesInSearch, on -> {
            if (!filling) {
                desk.setLibraries(on);
            }
        });
        HBox.setHgrow(field, Priority.ALWAYS);
        scope.setMinWidth(80);
        show(request);

        field.textProperty().addListener((o, was, now) -> set(request.withText(now)));
        for (Match m : Match.values()) {
            field.matching(m).addListener(o -> set(request.withWays(is(Match.CASE), is(Match.WORD), is(Match.REGEX), is(Match.ANY_WORD))));
        }
        kinds.valueProperty().addListener((o, was, now) -> set(request.withKind(now)));
        desk.onFilters(filters);
    }

    /** The window it is in was closed. */
    void dispose() {
        desk.removeFilters(filters);
    }

    SearchRequest request() {
        return request;
    }

    private boolean is(Match m) {
        return field.matching(m).get();
    }

    /** Shows another question without asking it. Where to look stays as it is. */
    void show(SearchRequest r) {
        filling = true;
        request = desk.filtered(r);
        field.setText(r.text());
        field.matching(Match.CASE).set(r.matchCase());
        field.matching(Match.WORD).set(r.wholeWord());
        field.matching(Match.REGEX).set(r.regex());
        field.matching(Match.ANY_WORD).set(r.anyWord());
        kinds.setValue(r.kind());
        filling = false;
        look();
    }

    private void set(SearchRequest r) {
        if (filling) {
            return;
        }
        SearchKind asked = Prefixes.of(r.text()).kind();
        request = asked == null || r.kind() == SearchKind.ALL || r.kind() == asked || r.kind() != request.kind() ? r : r.withKind(asked);
        filling = true;
        kinds.setValue(request.kind()); // a prefix such as "m:" moves the chip
        filling = false;
        look();
        changed.run();
    }

    private void filtersChanged() {
        SearchRequest r = desk.filtered(request);
        if (!r.equals(request)) {
            request = r;
            look();
            changed.run();
        }
    }

    /** Brings what depends on the question up to date. */
    private void look() {
        field.setInvalid(request.fault());
        scope.setText(request.scope().label());
        names.setText(names(request));
        names.setVisible(request.kind() == SearchKind.REFERENCES);
        names.setManaged(names.isVisible());
        filling = true;
        libraries.setSelected(request.libraries());
        filling = false;
        String whole = switch (request.kind()) {
            case REFERENCES -> "References compares whole names. Write * for the part that can be anything";
            case BYTECODE -> "Bytecode looks for a part of the instruction, for example java.sql.Connection.prepare";
            default -> null;
        };
        for (Match m : Match.values()) {
            field.setUnavailable(m, whole != null ? whole : m == Match.ANY_WORD && request.regex() ? "In a regular expression write one|other" : null);
        }
    }

    /** Without room for the check box, "Include libraries" is in the menu of the scope. */
    void setNarrow(boolean on) {
        narrow = on;
        libraries.setVisible(!on);
        libraries.setManaged(!on);
    }

    // ------------------------------------------------------------------ where to look

    private List<MenuItem> scopes() {
        List<SearchScope> all = new ArrayList<>();
        all.add(SearchScope.EVERYWHERE);
        desk.lens.workspace().roots().stream().limit(ROOTS).map(SearchScope::of).forEach(all::add);
        List<SearchScope> here = openFile();
        List<MenuItem> m = new ArrayList<>();
        m.add(Menus.section("Search in"));
        all.forEach(s -> m.add(item(s, s.label())));
        List<SearchScope> more = here.stream().filter(s -> all.stream().noneMatch(s::same)).toList();
        if (!more.isEmpty()) {
            m.add(Menus.section("Around the open file"));
            more.forEach(s -> m.add(item(s, s.label())));
        }
        if (all.stream().noneMatch(desk.scope()::same) && more.stream().noneMatch(desk.scope()::same)) {
            m.add(Menus.line());
            m.add(item(desk.scope(), desk.scope().label()));
        }
        if (narrow) {
            m.add(Menus.line());
            m.add(Menus.check("Include libraries", request.libraries(), desk::setLibraries));
        }
        return m;
    }

    private MenuItem item(SearchScope s, String text) {
        return Menus.choice(text.replace("_", "__"), desk.scope().same(s), () -> desk.setScope(s));
    }

    /** The archive and the folder of the file in front. */
    private List<SearchScope> openFile() {
        Editor e = desk.workbench.editors().current();
        Entry file = e == null ? null : EditorArea.fileOf(e.input());
        if (file == null) {
            return List.of();
        }
        List<SearchScope> out = new ArrayList<>();
        Archive a = file.archive();
        if (desk.lens.workspace().roots().contains(a.outermost())) {
            out.add(SearchScope.of(a));
            int slash = file.path().lastIndexOf('/');
            if (slash > 0) {
                String folder = file.path().substring(0, slash);
                out.add(new SearchScope(a, List.of(folder + "/"), file.path().endsWith(".class") ? folder.replaceFirst("^(WEB-INF|BOOT-INF)/classes/", "").replace('/', '.') : folder));
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ what References looks for

    static String names(SearchRequest r) {
        String kinds = r.names().size() == NAMES.size() ? "All names" : r.names().isEmpty() ? "No names"
                : NAMES.keySet().stream().filter(r.names()::contains).map(NAMES::get).collect(Collectors.joining(", "));
        return r.declarations() == r.references() ? kinds : kinds + (r.declarations() ? ", declared" : ", used");
    }

    private List<MenuItem> nameItems() {
        List<MenuItem> m = new ArrayList<>();
        m.add(Menus.section("Names of"));
        NAMES.forEach((k, label) -> m.add(Menus.check(label, request.names().contains(k), on -> {
            Set<ConstantPoolSearch.Kind> now = EnumSet.noneOf(ConstantPoolSearch.Kind.class);
            now.addAll(request.names());
            if (on) {
                now.add(k);
            } else {
                now.remove(k);
            }
            look(now, request.declarations(), request.references());
        })));
        m.add(Menus.item(null, "All of Them", null, () -> look(NAMES.keySet(), request.declarations(), request.references())));
        m.add(Menus.section("Where they are"));
        m.add(Menus.check("Declared", request.declarations(), on -> look(request.names(), on, request.references())));
        m.add(Menus.check("Used", request.references(), on -> look(request.names(), request.declarations(), on)));
        return m;
    }

    private void look(Set<ConstantPoolSearch.Kind> kinds, boolean declared, boolean used) {
        SearchRequest r = request.withNames(kinds, declared, used);
        desk.rememberNames(r);
        set(r);
    }

    /** "3 fields". */
    static String counted(ConstantPoolSearch.Kind k, int n) {
        String many = NAMES.get(k).toLowerCase(java.util.Locale.ROOT);
        return com.javalens.fx.components.Texts.count(n, many.substring(0, many.length() - 1), many);
    }
}
