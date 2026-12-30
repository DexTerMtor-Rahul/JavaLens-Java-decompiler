package com.javalens.fx.features.compare;

import com.javalens.core.RecompileCheck;
import com.javalens.core.RecompileCheck.Result;
import com.javalens.core.SourceDocument;
import com.javalens.core.TaskScheduler.Priority;
import com.javalens.fx.components.Dialog;
import com.javalens.fx.components.RowActions;
import com.javalens.fx.components.RowContent;
import com.javalens.fx.components.Rows;
import com.javalens.fx.components.Texts;
import com.javalens.fx.components.Tone;
import com.javalens.fx.workbench.Workbench;
import com.javalens.ui.common.platform.Messages;
import com.javalens.ui.common.platform.Services;
import com.javalens.ui.common.theme.DesignTokens;
import javafx.scene.control.ListView;
import javafx.scene.layout.VBox;

import java.util.function.IntConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Compiles what an engine made, against the classes that are open, and tells what the compiler says. */
final class Recompiling {
    private static final Pattern MESSAGE = Pattern.compile("line (-?\\d+): (.*)", Pattern.DOTALL);

    /** @param line from 1, or 0 when the message is about no line */
    private record Fault(int line, String text) {
        static Fault of(String message) {
            Matcher m = MESSAGE.matcher(message);
            return m.matches() ? new Fault(Math.max(0, Integer.parseInt(m.group(1))), m.group(2)) : new Fault(0, message);
        }
    }

    private static final int MOST_ROWS = 10;

    private Recompiling() {
    }

    static Result run(Services s, SourceDocument d) {
        return RecompileCheck.check(s.lens().workspace(), d.archive(), d.internalName(), d.text());
    }

    static String errors(Result r) {
        return Texts.count(r.errors(), "compile error", "compile errors");
    }

    /** @param go goes to a line of the code, from 1 */
    static void check(Workbench w, SourceDocument d, IntConsumer go) {
        Services s = w.services();
        s.tasks().run("Compiling " + d.simpleName(), Priority.NAVIGATE, t -> run(s, d)).whenComplete((r, error) -> s.ui().execute(() -> {
            if (error != null) {
                s.messages().error("The check failed: " + Messages.reason(error), error);
            } else if (!r.available()) {
                s.messages().toast(Messages.Level.WARNING, "The check needs a Java compiler, and this Java has none. Start JavaLens with a JDK.", null);
            } else if (r.ok()) {
                s.messages().toast(Messages.Level.SUCCESS, "The code of " + d.simpleName() + " from " + d.engineName() + " can be compiled again", null);
            } else {
                show(w, d, r, go);
            }
        }));
    }

    static void show(Workbench w, SourceDocument d, Result r, IntConsumer go) {
        Dialog[] box = new Dialog[1];
        ListView<Fault> rows = Rows.list("Compile errors", f -> RowContent.of(Tone.DANGER.glyph(), f.text().strip().replaceAll("\\s*\\R\\s*", " · "))
                .atRight(f.line() == 0 ? null : "line " + f.line()).tip(f.text().strip()), new RowActions<Fault>().onOpen(f -> {
            if (f.line() == 0) {
                return false;
            }
            box[0].close();
            go.accept(f.line());
            return true;
        }).openOnClick());
        r.messages().stream().map(Fault::of).forEach(rows.getItems()::add);
        Rows.fit(rows, MOST_ROWS);
        rows.getSelectionModel().select(0);
        VBox body = new VBox(DesignTokens.SPACE_3, Texts.wrapped(Texts.muted("The code from " + d.engineName()
                + " was compiled against the classes of the open archives. Classes that aren't open count as errors too."
                + (r.errors() > r.messages().size() ? " These are the first " + r.messages().size() + "." : ""))), rows);
        box[0] = new Dialog(d.simpleName() + " has " + errors(r), body).wide().cancel("Close");
        w.ask(box[0]);
    }
}
