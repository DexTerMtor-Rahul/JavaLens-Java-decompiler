package com.javalens.fx.components;

import com.javalens.fx.Fx;
import com.javalens.fx.components.Crumbs.Crumb;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Spinner;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class PartsTest {
    private final List<String> log = new ArrayList<>();

    @Test
    void escapeClearsASearchFieldBeforeItLeaves() {
        Fx.run(() -> {
            SearchField f = new SearchField("Search", "", SearchField.Match.CASE, SearchField.Match.REGEX);
            VBox around = new VBox(f);
            around.setOnKeyPressed(e -> {
                if (e.getCode() == KeyCode.ESCAPE) {
                    log.add("leave");
                }
            });
            Fx.show(around, 400, 100);
            f.setText("order");
            Fx.press(f, KeyCode.ESCAPE);
            assertThat(f.getText()).isEmpty();
            assertThat(log).isEmpty();
            Fx.press(f, KeyCode.ESCAPE);
            assertThat(log).containsExactly("leave");

            Fx.press(f, KeyCode.R, KeyCode.ALT);
            assertThat(f.matching(SearchField.Match.REGEX).get()).isTrue();
            assertThat(f.matching(SearchField.Match.CASE).get()).isFalse();
            f.setInvalid("The bracket is never closed");
            assertThat(f.getAccessibleHelp()).isEqualTo("The bracket is never closed");
            f.setInvalid(null);
            assertThat(f.getAccessibleHelp()).isNull();
        });
    }

    @Test
    void aChooserIsUsedFromItsBox() {
        Fx.run(() -> {
            Chooser<String> c = new Chooser<>("Recent files", "", s -> Stream.of("alpha", "beta", "gamma").filter(x -> x.contains(s)).toList(),
                    s -> RowContent.of(null, s), "Nothing", s -> log.add("open " + s), s -> log.add("beside " + s));
            Fx.show(new StackPane(c), 700, 400);
            SearchField box = (SearchField) c.getChildren().get(0);
            ListView<?> list = (ListView<?>) c.lookup(".jl-rows");
            assertThat(list.getSelectionModel().getSelectedItem()).as("Enter works at once").isEqualTo("alpha");
            Fx.press(box, KeyCode.DOWN);
            Fx.press(box, KeyCode.ENTER);
            Fx.press(box, KeyCode.DOWN);
            Fx.press(box, KeyCode.DOWN);
            assertThat(list.getSelectionModel().getSelectedItem()).as("it goes round").isEqualTo("alpha");
            Fx.press(box, KeyCode.UP);
            Fx.press(box, KeyCode.ENTER, KeyCode.CONTROL);
            box.setText("bet");
            Fx.press(box, KeyCode.ENTER);
            assertThat(log).containsExactly("open beta", "beside gamma", "open beta");
            box.setText("nothing like this");
            Fx.press(box, KeyCode.DOWN);
            Fx.press(box, KeyCode.ENTER);
            assertThat(log).hasSize(3);
        });
    }

    @Test
    void aNarrowBarKeepsItsTextAndItsFirstAction() {
        Fx.run(() -> {
            List<String> done = new ArrayList<>();
            List<Button> links = Stream.of("Give it more time", "Align to original lines", "Original source")
                    .map(t -> Buttons.link(t, () -> done.add(t))).toList();
            InfoBar bar = new InfoBar(Tone.WARNING, "CFR was used, because Vineflower took longer than 5 s for this class, which is very large", links, null);
            MenuButton more = (MenuButton) bar.getChildren().stream().filter(MenuButton.class::isInstance).findFirst().orElseThrow();
            Fx.show(new VBox(bar), 1300, 200);
            assertThat(links).allMatch(Node::isVisible);
            assertThat(more.isVisible()).isFalse();
            bar.setMaxWidth(720);
            Fx.layout(bar);
            assertThat(links).extracting(Node::isVisible).containsExactly(true, false, false);
            assertThat(more.getItems()).extracting(MenuItem::getText).containsExactly("Align to original lines", "Original source");
            more.getItems().get(1).fire();
            assertThat(done).containsExactly("Original source");
            bar.setMaxWidth(380);
            Fx.layout(bar);
            assertThat(links).noneMatch(Node::isVisible);
            assertThat(more.getItems()).hasSize(3);
        });
    }

    @Test
    void crumbsWithoutRoomKeepBothEnds() {
        Fx.run(() -> {
            Crumbs c = new Crumbs();
            Fx.show(new StackPane(c), 900, 60);
            c.show(Stream.of("FCUBS.ear", "PMAchDebitIn.jar", "com.ofss.fcubs.ach", "ACHDebitInDispatchEJBBean", "dispatch")
                    .map(s -> new Crumb(s, null, () -> log.add(s))).toList());
            Fx.layout(c);
            MenuButton more = (MenuButton) c.lookup(".menu-button");
            assertThat(more.isVisible()).isFalse();
            c.setMaxWidth(320);
            Fx.layout(c);
            assertThat(more.isVisible()).isTrue();
            List<String> shown = c.getChildrenUnmodifiable().stream().filter(n -> n instanceof Button && n.isVisible()).map(n -> ((Button) n).getText()).toList();
            assertThat(shown).startsWith("FCUBS.ear").endsWith("dispatch");
            assertThat(shown.size() + more.getItems().size()).as("nothing is lost").isEqualTo(5);
            more.getItems().get(0).fire();
            assertThat(log).containsExactly("PMAchDebitIn.jar");
            assertThat(c.getChildrenUnmodifiable()).filteredOn(Node::isVisible).allSatisfy(n -> assertThat(n.getBoundsInParent().getMaxX()).isLessThanOrEqualTo(321));
        });
    }

    @Test
    void theSplitterMovesWithTheKeysAndStaysInTheWindow() {
        Fx.run(() -> {
            Region a = new Region();
            Region b = new Region();
            SplitBox s = new SplitBox("panel", Orientation.HORIZONTAL, a, b, true, 200, 120);
            Fx.show(s, 600, 100);
            Node line = s.lookup(".jl-split-grab");
            assertThat(a.getWidth()).isEqualTo(200);
            Fx.press(line, KeyCode.RIGHT);
            Fx.layout(s);
            assertThat(a.getWidth()).isEqualTo(216);
            for (int i = 0; i < 50; i++) {
                Fx.press(line, KeyCode.LEFT);
            }
            Fx.layout(s);
            assertThat(a.getWidth()).isEqualTo(120);
            Fx.click(line, 2, false);
            Fx.layout(s);
            assertThat(a.getWidth()).isEqualTo(200);
            a.setVisible(false);
            Fx.layout(s);
            assertThat(b.getWidth()).as("a hidden panel leaves no gap").isEqualTo(600);
            assertThat(line.isVisible()).isFalse();
        });
    }

    @Test
    void aTypedNumberIsKeptAndLimited() {
        Fx.run(() -> {
            HBox box = (HBox) Fields.number("Font size", 8, 40, 13, 1, "px", v -> log.add("" + v));
            Button other = Buttons.normal("Other", () -> { });
            Fx.show(new VBox(box, other), 300, 100);
            Spinner<?> s = (Spinner<?>) box.getChildren().get(0);
            for (String typed : List.of("18", "99", "abc")) {
                s.getEditor().requestFocus();
                s.getEditor().setText(typed);
                other.requestFocus();
            }
            assertThat(log).containsExactly("18", "40");
            assertThat(s.getEditor().getText()).as("a wrong text gives the last number back").isEqualTo("40");
            s.getEditor().requestFocus();
            s.getEditor().setText("1");
            Fx.press(s.getEditor(), KeyCode.ENTER);
            assertThat(log).as("Enter takes it too").containsExactly("18", "40", "8");
            assertThat(s.getEditor().getText()).isEqualTo("8");
        });
    }

    @Test
    void loadingShowsOnlyWhenItTakesTime() {
        Fx.run(() -> {
            Region content = new Region();
            StateView v = new StateView(content);
            Fx.show(v, 300, 200);
            v.showLoading("Reading…", () -> { });
            assertThat(v.getChildren()).containsExactly(content);
            v.showContent();
            v.showLoading("Reading…", () -> log.add("stop"));
            Fx.await("the message", () -> !v.getChildren().contains(content));
            Fx.layout(v);
            ((Button) v.lookup(".button")).fire();
            assertThat(log).containsExactly("stop");
        });
    }

    /** A long wait is when people go to another program; then JavaFX calls nothing of this window focused. */
    @Test
    void theKeyboardIsInTheContentAfterAWaitInAnotherWindow() {
        Fx.run(() -> {
            Button elsewhere = new Button("Project");
            ListView<String> content = new ListView<>();
            StateView v = new StateView(content);
            Scene scene = new Scene(new HBox(elsewhere, v), 300, 200); // in no window, so nothing in it is focused
            Fx.layout(v);
            v.requestFocus();
            assertThat(content.isFocused()).isFalse();
            assertThat(scene.getFocusOwner()).isSameAs(content);
            v.showLoading("Reading…", () -> { });
            Fx.await("the message", () -> !v.getChildren().contains(content));
            v.showContent();
            assertThat(v.getScene().getFocusOwner()).isSameAs(content);
        });
    }

    @Test
    void aHiddenStatusSegmentLeavesNoDivider() {
        Fx.run(() -> {
            StatusBar.Segment s = StatusBar.Segment.text("Java 21", null);
            HBox bar = new HBox(s);
            Fx.show(bar, 300, 40);
            assertThat(bar.prefWidth(-1)).isPositive();
            s.setText("");
            assertThat(bar.prefWidth(-1)).isZero();
        });
    }
}
