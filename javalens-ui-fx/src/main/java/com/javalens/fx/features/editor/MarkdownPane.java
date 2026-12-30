package com.javalens.fx.features.editor;

import com.javalens.fx.components.SearchField;
import com.javalens.fx.theme.AppTheme;
import com.javalens.ui.common.editor.Place;
import com.javalens.ui.common.markdown.MarkdownHtml;
import com.javalens.ui.common.text.TextFinder;
import com.javalens.ui.common.theme.ThemePalette;
import javafx.concurrent.Worker;
import javafx.scene.web.WebView;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.events.EventListener;
import org.w3c.dom.events.EventTarget;

import java.awt.Desktop;
import java.net.URI;
import java.util.function.BooleanSupplier;

/** A rendered preview of Markdown text, mermaid diagrams included. A link opens in the system browser. */
final class MarkdownPane extends Pane {
    private final WebView web;
    private final String text;
    private ThemePalette shown;

    MarkdownPane(FileEditor editor, String text) {
        this(editor, new WebView(), text);
    }

    private MarkdownPane(FileEditor editor, WebView web, String text) {
        super(editor, View.PREVIEW, web);
        this.web = web;
        this.text = text;
        web.getEngine().getLoadWorker().stateProperty().addListener((obs, was, now) -> {
            if (now == Worker.State.SUCCEEDED) {
                interceptLinks();
                ready();
            } else if (now == Worker.State.FAILED) {
                state.showError("The preview could not be shown", this::load);
            }
        });
        load();
    }

    private void load() {
        unready();
        state.showLoading("Rendering " + editor.entry.name() + "…", null);
        shown = AppTheme.palette();
        web.getEngine().loadContent(MarkdownHtml.render(text, shown), "text/html");
    }

    /** A click on a link leaves this pane alone and opens in the system browser instead. */
    private void interceptLinks() {
        Document doc = web.getEngine().getDocument();
        if (doc == null) {
            return;
        }
        EventListener onClick = event -> {
            Element a = closestAnchor(event.getTarget());
            String href = a == null ? null : a.getAttribute("href");
            if (href == null || href.isEmpty()) {
                return;
            }
            event.preventDefault();
            try {
                Desktop.getDesktop().browse(URI.create(href));
                kit.hint("Opened in your browser");
            } catch (RuntimeException | java.io.IOException e) {
                kit.hint("Couldn't open the link");
            }
        };
        ((EventTarget) doc).addEventListener("click", onClick, true);
    }

    private static Element closestAnchor(Object target) {
        Node n = target instanceof Node ? (Node) target : null;
        while (n != null) {
            if (n instanceof Element e && "a".equalsIgnoreCase(e.getTagName())) {
                return e;
            }
            n = n.getParentNode();
        }
        return null;
    }

    @Override
    void look() {
        if (!shown.equals(AppTheme.palette())) {
            load();
        }
    }

    @Override
    void zoom(int step) {
        double z = step == 0 ? 1.0 : Math.max(0.5, Math.min(3.0, web.getZoom() + step * 0.1));
        web.setZoom(z);
    }

    @Override
    String position() {
        return Math.round(web.getZoom() * 100) + "%";
    }

    @Override
    Place.Left here() {
        return new Place.Left(view.name(), 1, 1, 1, 0);
    }

    @Override
    void arrive(Place p) {
    }

    @Override
    void askWhere() {
    }

    @Override
    String cannotAskWhere() {
        return "A preview has no lines";
    }

    @Override
    String cannotFind() {
        return "A preview has no text to search; switch to Text";
    }

    @Override
    SearchField.Match[] ways() {
        return new SearchField.Match[0];
    }

    @Override
    String findPrompt() {
        return "";
    }

    @Override
    String selectedForFind() {
        return "";
    }

    @Override
    int findFrom() {
        return 0;
    }

    @Override
    TextFinder.Matches search(TextFinder.Query q, BooleanSupplier stop) {
        return NO_MATCHES;
    }

    @Override
    void mark(TextFinder.Matches m, int current) {
    }

    @Override
    void reveal(int from, int to) {
    }
}
