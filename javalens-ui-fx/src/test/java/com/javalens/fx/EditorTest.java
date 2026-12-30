package com.javalens.fx;

import com.javalens.api.decompile.ClassRequest;
import com.javalens.api.vfs.Entry;
import com.javalens.decompiler.DecompileService;
import com.javalens.fx.components.Crumbs;
import com.javalens.fx.components.PictureView;
import com.javalens.fx.components.code.CodeView;
import com.javalens.fx.components.code.HexView;
import com.javalens.fx.components.code.LineNumbers;
import com.javalens.fx.workbench.EditorArea.How;
import com.javalens.testkit.SampleArchives;
import com.javalens.ui.common.editor.Place;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.Labeled;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextField;
import javafx.scene.input.Clipboard;
import javafx.scene.input.KeyCode;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInfo;
import org.junit.jupiter.api.io.TempDir;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;

/** What an open file shows and does: views, engines, find, links, quick info, places and failures. */
class EditorTest {
    @TempDir
    static Path tmp;
    static Path ear;
    static Path extras;
    Path home;

    @BeforeAll
    static void archives() throws IOException {
        ear = SampleArchives.writeOrderServiceEar(tmp.resolve("order-service.ear"));
        Map<String, byte[]> files = new TreeMap<>();
        byte[] whole = SampleArchives.compile(Map.of("broken/Broken.java",
                "package broken; public class Broken { public int total(int a) { return a * 2 + \"x\".length(); } }")).values().iterator().next();
        files.put("broken/Broken.class", Arrays.copyOf(whole, whole.length - 60));
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        javax.imageio.ImageIO.write(new BufferedImage(40, 20, BufferedImage.TYPE_INT_ARGB), "png", png);
        files.put("logo.png", png.toByteArray());
        files.put("data.bin", new byte[]{0, 1, 2, 3, (byte) 0xCA, (byte) 0xFE, 0, 9, 8, 7, 0, 0});
        files.put("empty.txt", new byte[0]);
        files.put("server.log", ("ERROR order failed\njava.lang.IllegalStateException: no price\n"
                + "\tat com.acme.order.service.OrderService.placeOrder(OrderService.java:24)\n").getBytes(StandardCharsets.UTF_8));
        extras = tmp.resolve("extras.zip");
        Files.write(extras, SampleArchives.zip(files, n -> false));
    }

    @BeforeEach
    void ownHome(TestInfo t) {
        home = tmp.resolve(t.getTestMethod().orElseThrow().getName());
    }

    private static String textOfLine(CodeView v) {
        return v.document().lines().line(v.caretLine()).strip();
    }

    /** Clicks on the first character of a part of the text. */
    private static void click(CodeView v, String part, KeyCode... held) {
        App.caret(v, part);
        Fx.layout(v);
        Bounds b = v.boundsOf(v.caret());
        Canvas text = v.getChildrenUnmodifiable().stream().filter(n -> n instanceof Canvas && n.getCursor() == Cursor.TEXT)
                .map(Canvas.class::cast).findFirst().orElseThrow();
        Point2D at = text.screenToLocal(b.getMinX() + 2, b.getCenterY());
        Fx.clickAt(text, at.getX(), at.getY(), 1, held);
    }

    private static HexView hex(App app) {
        Fx.await("the bytes are there", () -> {
            HexView h = App.in(app.workbench.editors().current(), HexView.class);
            return h != null && h.data().length > 0;
        });
        app.layout();
        return App.in(app.workbench.editors().current(), HexView.class);
    }

    private static List<String> crumbs(App app) {
        app.layout();
        return App.in(app.workbench.editors().current(), Crumbs.class).getChildrenUnmodifiable().stream().filter(Node::isVisible)
                .filter(Labeled.class::isInstance).map(n -> ((Labeled) n).getText()).filter(x -> !x.isEmpty()).toList();
    }

    // ------------------------------------------------------------------ views and engines

    @Test
    void sourceAndBytecodeStayAtTheSameLine() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                CodeView source = app.code("OrderService.class");
                app.members();
                App.caret(source, "priceOf");
                String line = textOfLine(source);
                app.run("showBytecode");
                CodeView bytecode = app.code();
                assertThat(bytecode).isNotSameAs(source);
                Fx.await("the place", () -> bytecode.caretLine() > 0);
                assertThat(bytecode.document().text()).contains("INVOKEVIRTUAL");
                App.caret(bytecode, "PricingEngine.priceOf");
                app.run("toggleBytecode");
                assertThat(app.code()).isSameAs(source);
                assertThat(textOfLine(source)).isEqualTo(line);

                App.caret(source, "validate(OrderRequest"); // the head of a method has no number of its own
                app.run("showBytecode");
                assertThat(textOfLine(app.code())).contains("validate(Lcom/acme/order/model/OrderRequest;)V");
            }
        });
    }

    @Test
    void anotherEngineIsOnlyForThisClassAndKeepsTheLine() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                CodeView v = app.code("OrderService.class");
                App.caret(v, "priceOf");
                App.menuOf("Decompiler for this class: Vineflower").stream().filter(i -> i.getText().startsWith("CFR")).findFirst().orElseThrow().fire();
                Fx.await("CFR is done", () -> App.says("Decompiled by CFR"));
                assertThat(textOfLine(v)).contains("priceOf");
                assertThat(app.lens.settings().engine).isEqualTo("vineflower");
                app.code("OrderRequest.class");
                Fx.await("the bar", () -> App.says("Decompiled by Vineflower"));
            }
        });
    }

    /** What an engine does with a very large class: it needs longer than it gets, so another one is used. */
    @Test
    void anEngineThatRanOutOfTimeCanGetMoreOfIt() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                Entry service = app.entry("OrderService.class");
                ClassRequest r = app.lens.sources().request(service, app.lens.settings().optionsFor("vineflower"));
                app.lens.decompiler().cache().putFailure(DecompileService.cacheKey(r, app.lens.engines().byId("vineflower").orElseThrow()),
                        "Vineflower timed out after 60000 ms", 60_000, false);
                CodeView v = app.code("OrderService.class");
                assertThat(App.says("CFR was used, because Vineflower took longer than 60 s")).isTrue();
                App.caret(v, "priceOf");
                Fx.click(App.find("Give it more time"));
                Fx.await("Vineflower is done", () -> App.says("Decompiled by Vineflower"));
                assertThat(textOfLine(v)).as("the line stays in front").contains("priceOf");
                assertThat(App.has("Give it more time")).isFalse();
            }
        });
    }

    @Test
    void aBrokenClassSaysWhatFailedAndOffersAWayOut() {
        Fx.run(() -> {
            try (App app = new App(home).open(extras)) {
                app.workbench.editors().open(app.entry("Broken.class"));
                Fx.await("the failure", () -> App.says("No engine can decompile this class"));
                app.layout();
                assertThat(App.says("Vineflower failed")).isTrue();
                assertThat(App.says("CFR failed")).isTrue();
                assertThat(App.says("its members are unknown")).as("in Structure").isTrue();
                assertThat(App.nameOf(app.stage.getScene().getFocusOwner())).as("the keyboard is on the way out").isEqualTo("Try again");
                app.run("find");
                App.awaitText("Find in Editor: the file can't be read");
                Fx.click(App.find("Try again"));
                Fx.await("the bytes are offered again", () -> App.has("Show bytes"));
                Fx.click(App.find("Show bytes"));
                assertThat(hex(app).data()).startsWith(0xCA, 0xFE, 0xBA, 0xBE);
            }
        });
    }

    @Test
    void linesCanBeAlignedAndTheNumbersChange() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                CodeView v = app.code("OrderService.class");
                App.caret(v, "priceOf");
                Fx.await("the bar", () -> App.has("Align to original lines"));
                Fx.click(App.find("Align to original lines"));
                Fx.await("the lines are aligned", () -> App.has("Undo line alignment"));
                assertThat(textOfLine(v)).contains("priceOf");
                assertThat(v.document().originalLines()[v.caretLine()]).isEqualTo(v.caretLine() + 1);
                app.run("realign");
                Fx.await("they are not", () -> App.has("Align to original lines"));

                LineNumbers before = v.options().numbers();
                app.run("lineNumbers");
                assertThat(v.options().numbers()).isNotEqualTo(before);
            }
        });
    }

    // ------------------------------------------------------------------ names

    @Test
    void ctrlClickGoesToTheDeclarationAndBackReturns() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                CodeView v = app.code("OrderService.class");
                app.members();
                click(v, "priceOf", KeyCode.CONTROL);
                Fx.await("the other class", () -> "PricingEngine".equals(app.workbench.editors().current().name()));
                CodeView there = app.code();
                Fx.await("the method", () -> "priceOf".equals(there.selectedText()));
                app.run("back");
                assertThat(app.workbench.editors().current().name()).isEqualTo("OrderService");
                assertThat(textOfLine(v)).contains("priceOf");

                App.caret(v, "{");
                app.run("declaration");
                Fx.await("the answer", () -> App.says("No declaration found here"));
            }
        });
    }

    @Test
    void aLineOfAStackTraceLeadsToTheClass() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear, extras)) {
                CodeView log = app.code("server.log");
                Fx.await("the links are found", () -> {
                    if (app.workbench.editors().current().name().equals("server.log")) {
                        App.caret(log, "OrderService.placeOrder");
                        app.run("declaration");
                    }
                    return "OrderService".equals(app.workbench.editors().current().name());
                });
                CodeView v = app.code();
                Fx.await("the line", () -> v.caretLine() > 0);
                assertThat(v.document().originalLines()[v.caretLine()]).isEqualTo(24);
                app.run("back");
                App.caret(log, "failed");
                app.run("declaration");
                App.awaitText("Nothing of the open archives is named here");
            }
        });
    }

    @Test
    void quickInfoShowsACardOrSaysThatThereIsNothing() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                CodeView v = app.code("OrderService.class");
                app.members();
                App.caret(v, "priceOf");
                Fx.press(v, KeyCode.Q, KeyCode.CONTROL);
                Fx.await("its usages are counted", () -> App.says(" usage"));
                Bounds word = v.boundsOf(v.caret());
                Node card = App.visible().stream().filter(n -> n.getStyleClass().contains("jl-info-card")).findFirst().orElseThrow();
                Bounds at = card.localToScreen(card.getLayoutBounds());
                assertThat(at.getMinX()).as("under the word").isBetween(word.getMinX() - 1, word.getMinX() + 1);
                assertThat(at.getMinY()).isBetween(word.getMaxY(), word.getMaxY() + 8);
                Fx.press(v, KeyCode.ESCAPE);
                Fx.await("the card is gone", () -> !App.says(" usage"));
                App.caret(v, "}");
                app.run("quickInfo");
                Fx.await("the answer", () -> App.says("Nothing is known about this place"));
            }
        });
    }

    @Test
    void thePathFollowsTheCaretAndOpensTheMembers() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                CodeView v = app.code("OrderService.class");
                app.members();
                assertThat(crumbs(app)).endsWith("OrderService");
                App.caret(v, "priceOf");
                assertThat(crumbs(app)).endsWith("placeOrder()");
                app.run("gotoLine");
                TextField field = App.field("Go to Line");
                field.setText("1");
                Fx.press(field, KeyCode.ENTER);
                assertThat(crumbs(app)).as("after a jump, too").endsWith("OrderService");

                App.caret(v, "validate(OrderRequest");
                app.layout();
                Fx.click(App.find("validate()"));
                ListView<?> list = (ListView<?>) App.visible().stream().filter(n -> n instanceof ListView && "Members of OrderService".equals(n.getAccessibleText()))
                        .findFirst().orElseThrow();
                assertThat(list.getSelectionModel().getSelectedIndex()).as("starts at the member of the caret").isPositive();
                TextField box = App.field("Members of OrderService");
                box.setText("place");
                Fx.press(box, KeyCode.ENTER);
                Fx.await("the member", () -> "placeOrder".equals(v.selectedText()));
            }
        });
    }

    @Test
    void namesCanBeCopied() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                CodeView v = app.code("OrderService.class");
                app.members();
                App.caret(v, "placeOrder(");
                app.run("copyReference");
                assertThat(Clipboard.getSystemClipboard().getString()).startsWith("com.acme.order.service.OrderService#placeOrder");
                app.run("copyQualifiedName");
                assertThat(Clipboard.getSystemClipboard().getString()).startsWith("com.acme.order.service.OrderService.placeOrder");
            }
        });
    }

    // ------------------------------------------------------------------ places and find

    @Test
    void goToLineShowsEveryLineWhileTypingAndEscReturns() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                CodeView v = app.code("OrderService.class");
                v.select(10, 14);
                Fx.press(v, KeyCode.G, KeyCode.CONTROL);
                TextField field = App.field("Go to Line");
                field.setText("21:4");
                assertThat(v.caretLine()).isEqualTo(20);
                field.setText("9999");
                app.layout();
                assertThat(App.says("Type a line from 1 to")).isTrue();
                Fx.press(field, KeyCode.ENTER);
                assertThat(App.field("Go to Line").isVisible()).as("stays open").isTrue();
                Fx.press(field, KeyCode.ESCAPE);
                Fx.await("it is closed", () -> !App.has("Go to Line"));
                assertThat(v.selectionStart()).isEqualTo(10);
                assertThat(v.selectionEnd()).isEqualTo(14);
                assertThat(app.stage.getScene().getFocusOwner()).isSameAs(v);
            }
        });
    }

    @Test
    void findKeepsTheMatchWhileTypingGoesOn() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                CodeView v = app.code("OrderService.class");
                v.goTo(0, 0, false);
                Fx.press(v, KeyCode.F, KeyCode.CONTROL);
                TextField field = App.field("Find in this file");
                field.setText("OrderRequest");
                Fx.await("a match", () -> v.selectedText().equalsIgnoreCase("OrderRequest"));
                int longer = v.selectionStart();
                field.setText("OrderReques");
                Fx.await("the same match", () -> v.selectedText().equalsIgnoreCase("OrderReques"));
                assertThat(v.selectionStart()).as("a letter more or less doesn't skip it").isEqualTo(longer);
                Fx.press(field, KeyCode.ENTER);
                assertThat(v.selectionStart()).isGreaterThan(longer);
                Fx.press(field, KeyCode.ENTER, KeyCode.SHIFT);
                assertThat(v.selectionStart()).isEqualTo(longer);

                field.setText("no such text");
                Fx.await("the answer", () -> App.says("No match"));
                Fx.press(field, KeyCode.ESCAPE);
                app.layout();
                assertThat(App.has("Find in this file")).isFalse();
                assertThat(app.stage.getScene().getFocusOwner()).isSameAs(v);
            }
        });
    }

    // ------------------------------------------------------------------ bytes, pictures, other files

    @Test
    void bytesAreSearchedCopiedAndHaveNoBookmarks() {
        Fx.run(() -> {
            try (App app = new App(home).open(extras)) {
                app.workbench.editors().open(app.entry("data.bin"));
                HexView h = hex(app);
                app.run("find");
                TextField field = App.field("Find in this file");
                field.setText("CA FE");
                Fx.await("the bytes", () -> h.selectionStart() == 4 && h.selectionEnd() == 6);
                Fx.press(field, KeyCode.ESCAPE);
                Fx.press(h, KeyCode.C, KeyCode.CONTROL);
                assertThat(Clipboard.getSystemClipboard().getString().strip()).isEqualTo("CA FE");
                app.run("gotoLine");
                TextField offset = App.field("Go to Offset");
                offset.setText("0x8");
                Fx.press(offset, KeyCode.ENTER);
                assertThat(h.caret()).isEqualTo(8);
                app.run("bookmark");
                App.awaitText("nly lines of text can have a bookmark");
                assertThat(app.services.bookmarks().all()).isEmpty();
            }
        });
    }

    @Test
    void theBytesOfAClassDoNotActOnTheHiddenSource() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                app.code("OrderService.class");
                app.run("showHex");
                HexView h = hex(app);
                h.requestFocus();
                h.select(0, 4);
                app.run("copy");
                assertThat(Clipboard.getSystemClipboard().getString().strip()).isEqualTo("CA FE BA BE");
                app.run("bookmark");
                assertThat(app.services.bookmarks().all()).isEmpty();
                App.awaitText("Switch to Source first");
            }
        });
    }

    @Test
    void aPictureShowsItsSizeAndCanBeZoomed() {
        Fx.run(() -> {
            try (App app = new App(home).open(extras)) {
                app.workbench.editors().open(app.entry("logo.png"));
                Fx.await("the picture", () -> App.in(app.workbench.editors().current(), PictureView.class) != null);
                app.layout();
                assertThat(App.says("40 × 20 px")).isTrue();
                assertThat(App.says("· 100%")).isTrue();
                app.run("zoomIn");
                assertThat(App.says("· 100%")).isFalse();
                app.run("gotoLine");
                App.awaitText("picture has no lines");
            }
        });
    }

    @Test
    void anEmptyFileOpensAsTextAndHasNoBytes() {
        Fx.run(() -> {
            try (App app = new App(home).open(extras)) {
                app.workbench.editors().open(app.entry("empty.txt"));
                Fx.await("the text", () -> App.in(app.workbench.editors().current(), CodeView.class) != null);
                app.layout();
                app.run("showHex");
                App.awaitText("Empty file");
                app.run("gotoLine");
                App.awaitText("file is empty");
            }
        });
    }

    @Test
    void whatChangesTheLookChangesAllEditors() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                CodeView a = app.code("OrderService.class");
                CodeView b = app.code("OrderRequest.class");
                double size = a.fontSize();
                Fx.press(b, KeyCode.EQUALS, KeyCode.CONTROL);
                assertThat(b.fontSize()).isGreaterThan(size);
                assertThat(a.fontSize()).isEqualTo(b.fontSize());
                app.run("zoomReset");
                assertThat(b.fontSize()).isEqualTo(size);
                CodeView again = app.code("OrderService.class");
                app.run("foldAll");
                assertThat(again.closedFolds().isEmpty()).isFalse();
                app.run("unfoldAll");
                assertThat(again.closedFolds().isEmpty()).isTrue();
            }
        });
    }

    @Test
    void aFileOpensAtAPlaceThatIsAskedForBeforeItIsRead() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                app.workbench.editors().open(app.entry("OrderService.class"), new Place.Original(24), How.KEEP);
                CodeView v = app.code();
                Fx.await("the line", () -> v.caretLine() > 0);
                assertThat(v.document().originalLines()[v.caretLine()]).isEqualTo(24);
            }
        });
    }

    @Test
    void theMenuOverTheCodeHasItsSectionsInOrder() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                CodeView v = app.code("OrderService.class");
                app.members();
                App.caret(v, "priceOf");
                List<String> items = App.contextMenu(v).stream().map(MenuItem::getText).filter(t -> t != null).toList();
                assertThat(items).containsSubsequence("Go to Declaration", "Go to Implementation", "Find Usages", "Type Hierarchy", "Callers", "Quick Info",
                        "Find in Editor…", "Search in Code…", "Search References…", "Quick Search for “priceOf”",
                        "Copy", "Copy Line", "Copy Reference", "Copy Qualified Name", "Select All", "Toggle Bookmark", "Select in Project",
                        "Source", "Bytecode", "Hex", "Compare Engines", "Collapse All Code", "Split Right");
                App.item(App.contextMenu(v), "Quick Search for “priceOf”").fire();
                assertThat(App.field("Quick search").getText()).isEqualTo("priceOf");
            }
        });
    }
}
