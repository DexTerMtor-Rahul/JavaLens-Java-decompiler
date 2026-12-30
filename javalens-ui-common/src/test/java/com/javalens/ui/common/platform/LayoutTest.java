package com.javalens.ui.common.platform;

import com.javalens.ui.common.platform.Layout.View;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.javalens.ui.common.platform.Dock.BOTTOM;
import static com.javalens.ui.common.platform.Dock.LEFT;
import static com.javalens.ui.common.platform.Dock.RIGHT;
import static org.assertj.core.api.Assertions.assertThat;

class LayoutTest {

    private static Layout layout(Layout.State saved) {
        Layout l = new Layout(saved);
        l.add(new View("project", "Project", "project", LEFT, true));
        l.add(new View("structure", "Structure", "structure", RIGHT, false));
        l.add(new View("hierarchy", "Hierarchy", "hierarchy", RIGHT, false));
        l.add(new View("search", "Search", "search", BOTTOM, false));
        l.add(new View("log", "Log", "log", BOTTOM, false));
        return l;
    }

    private static List<String> open(Layout l, Dock d) {
        return l.openIn(d).stream().map(View::id).toList();
    }

    @Test
    void aSideShowsSeveralViewsAndTheBottomOne() {
        Layout l = layout(null);
        assertThat(open(l, LEFT)).containsExactly("project");
        l.open("hierarchy");
        l.open("structure");
        assertThat(open(l, RIGHT)).as("in the order of the features, not of the clicks").containsExactly("structure", "hierarchy");
        l.open("search");
        l.open("log");
        assertThat(open(l, BOTTOM)).containsExactly("log");
        l.hide("log");
        assertThat(open(l, BOTTOM)).isEmpty();
        assertThat(l.lastOf(BOTTOM)).isEqualTo("log");
    }

    @Test
    void aMovedViewShowsInItsNewDock() {
        Layout l = layout(null);
        l.open("search");
        l.open("log");
        l.move("log", RIGHT);
        assertThat(open(l, RIGHT)).containsExactly("log");
        assertThat(open(l, BOTTOM)).as("nothing jumps in by itself").isEmpty();
        assertThat(l.lastOf(BOTTOM)).isEqualTo("search");
        l.move("project", BOTTOM);
        assertThat(open(l, LEFT)).isEmpty();
        assertThat(open(l, BOTTOM)).containsExactly("project");
    }

    @Test
    void theLayoutComesBack() {
        Layout l = layout(null);
        l.move("log", LEFT);
        l.open("structure");
        l.hide("project");
        l.setSize(RIGHT, 412);
        l.setShare("structure", 70);

        Layout again = layout(l.state());
        assertThat(open(again, LEFT)).containsExactly("log");
        assertThat(open(again, RIGHT)).containsExactly("structure");
        assertThat(again.size(RIGHT)).isEqualTo(412);
        assertThat(again.size(LEFT)).isEqualTo(LEFT.normal());
        assertThat(again.share("structure")).isEqualTo(70);

        again.reset();
        assertThat(open(again, LEFT)).containsExactly("project");
        assertThat(again.dockOf("log")).isEqualTo(BOTTOM);
        assertThat(again.size(RIGHT)).isEqualTo(RIGHT.normal());
    }

    @Test
    void aViewThatIsNewSinceLastTimeStartsAsItsFeatureWants() {
        Layout.State before = layout(null).state();
        before.docks.remove("project");
        before.open.remove("project");
        assertThat(open(layout(before), LEFT)).containsExactly("project");
    }

    @Test
    void nonsenseInTheFileIsIgnored() {
        Layout.State s = new Layout.State();
        s.docks.put("project", "TOP");
        s.sizes.put("LEFT", 3);
        s.shares = null;
        s.open = null;
        Layout l = layout(s);
        assertThat(l.dockOf("project")).isEqualTo(LEFT);
        assertThat(l.size(LEFT)).isEqualTo(LEFT.normal());
    }

    @Test
    void aSideClosesAndOpensAsItWas() {
        Layout l = layout(null);
        l.open("structure");
        l.open("hierarchy");
        l.toggle(RIGHT);
        assertThat(open(l, RIGHT)).isEmpty();
        l.toggle(RIGHT);
        assertThat(open(l, RIGHT)).containsExactly("structure", "hierarchy");

        l.toggle(BOTTOM);
        assertThat(open(l, BOTTOM)).as("never opened before: the first one").containsExactly("search");
        l.open("log");
        l.toggle(BOTTOM);
        l.toggle(BOTTOM);
        assertThat(open(l, BOTTOM)).containsExactly("log");
    }

    @Test
    void aSideDoesNotTakeBackWhatMovedAway() {
        Layout l = layout(null);
        l.open("structure");
        l.toggle(RIGHT);
        l.move("structure", LEFT);
        l.toggle(RIGHT);
        assertThat(open(l, RIGHT)).containsExactly("hierarchy");
        assertThat(open(l, LEFT)).contains("structure");
        l.move("hierarchy", LEFT);
        l.toggle(RIGHT);
        assertThat(open(l, RIGHT)).as("nothing is left there").isEmpty();
    }

    @Test
    void allViewsCanGoAndComeBack() {
        Layout l = new Layout(null);
        l.add(new Layout.View("a", "A", "file", Dock.LEFT, true));
        l.add(new Layout.View("b", "B", "file", Dock.BOTTOM, false));
        l.open("b");
        l.setSize(Dock.LEFT, 333);
        Layout.State before = l.state();
        l.hideAll();
        assertThat(l.openIn(Dock.LEFT)).isEmpty();
        assertThat(l.openIn(Dock.BOTTOM)).isEmpty();
        l.reopen(before);
        assertThat(l.isOpen("a")).isTrue();
        assertThat(l.isOpen("b")).isTrue();
        assertThat(l.size(Dock.LEFT)).isEqualTo(333);
    }
}
