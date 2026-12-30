package com.javalens.ui.common.markdown;

import com.javalens.ui.common.theme.ColorToken;
import com.javalens.ui.common.theme.ThemePalette;

import org.commonmark.Extension;
import org.commonmark.ext.gfm.tables.TablesExtension;
import org.commonmark.node.FencedCodeBlock;
import org.commonmark.node.Node;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.NodeRenderer;
import org.commonmark.renderer.html.HtmlNodeRendererContext;
import org.commonmark.renderer.html.HtmlRenderer;
import org.commonmark.renderer.html.HtmlWriter;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Markdown as one self-contained HTML document, coloured to match a {@link ThemePalette}. A fenced
 * block labelled {@code mermaid} becomes a diagram instead of a code block; the mermaid script is
 * only embedded in documents that actually have one. Raw HTML in the source is escaped rather than
 * passed through, and link/image URLs are sanitized: the file being rendered may come from an
 * untrusted archive.
 */
public final class MarkdownHtml {
    private static final List<Extension> EXTENSIONS = List.of(TablesExtension.create());
    private static final Parser PARSER = Parser.builder().extensions(EXTENSIONS).build();

    private MarkdownHtml() {
    }

    public static String render(String markdown, ThemePalette theme) {
        Node document = PARSER.parse(markdown);
        boolean[] mermaid = {false};
        HtmlRenderer renderer = HtmlRenderer.builder()
                .extensions(EXTENSIONS)
                .escapeHtml(true)
                .sanitizeUrls(true)
                .nodeRendererFactory(context -> new FencedCodeRenderer(context, mermaid))
                .build();
        String body = renderer.render(document);
        return document(body, theme, mermaid[0]);
    }

    private static String document(String body, ThemePalette theme, boolean mermaid) {
        StringBuilder out = new StringBuilder();
        out.append("<!DOCTYPE html><html><head><meta charset=\"utf-8\"><style>")
                .append(css(theme))
                .append("</style></head><body>")
                .append(body);
        if (mermaid) {
            out.append("<script>").append(MermaidScript.JS).append("</script>")
                    .append("<script>try{mermaid.initialize({startOnLoad:false,securityLevel:'strict',theme:'")
                    .append(theme.dark() ? "dark" : "default")
                    .append("'});mermaid.run({querySelector:'.mermaid',suppressErrors:true});}catch(e){}</script>");
        }
        return out.append("</body></html>").toString();
    }

    private static String css(ThemePalette t) {
        return """
                html,body{margin:0;padding:0;}
                body{background:%s;color:%s;font:14px/1.6 -apple-system,BlinkMacSystemFont,"Segoe UI",Roboto,Helvetica,Arial,sans-serif;padding:12px 20px 40px;}
                h1,h2,h3,h4,h5,h6{font-weight:600;margin:1.4em 0 0.6em;}
                h1{font-size:1.7em;border-bottom:1px solid %s;padding-bottom:0.3em;}
                h2{font-size:1.4em;border-bottom:1px solid %s;padding-bottom:0.25em;}
                h3{font-size:1.2em;}
                p,ul,ol,blockquote,table,pre{margin:0.6em 0;}
                a{color:%s;}
                hr{border:none;border-top:1px solid %s;margin:1.2em 0;}
                blockquote{margin-left:0;padding:0 1em;color:%s;border-left:4px solid %s;}
                code{font-family:ui-monospace,SFMono-Regular,"Cascadia Code",Consolas,"Courier New",monospace;background:%s;padding:0.15em 0.4em;border-radius:4px;font-size:0.92em;}
                pre{background:%s;padding:12px 14px;border-radius:6px;overflow:auto;border:1px solid %s;}
                pre code{background:none;padding:0;border-radius:0;font-size:0.88em;}
                pre.mermaid{background:none;border:none;padding:0;text-align:center;}
                table{border-collapse:collapse;width:max-content;max-width:100%%;}
                th,td{border:1px solid %s;padding:6px 12px;}
                th{background:%s;}
                img{max-width:100%%;}
                ::selection{background:%s;}
                """.formatted(
                t.hex(ColorToken.EDITOR_BG), t.hex(ColorToken.TEXT),
                t.hex(ColorToken.BORDER), t.hex(ColorToken.BORDER),
                t.hex(ColorToken.LINK),
                t.hex(ColorToken.BORDER),
                t.hex(ColorToken.TEXT_MUTED), t.hex(ColorToken.BORDER_STRONG),
                t.hex(ColorToken.PANEL_BG),
                t.hex(ColorToken.PANEL_BG), t.hex(ColorToken.BORDER),
                t.hex(ColorToken.BORDER),
                t.hex(ColorToken.PANEL_BG),
                t.hex(ColorToken.SELECTION));
    }

    /** Loaded from the classpath on first use, not at class init: most previews never need it. */
    private static final class MermaidScript {
        static final String JS = load();

        private static String load() {
            try (InputStream in = MarkdownHtml.class.getResourceAsStream("mermaid.min.js")) {
                if (in == null) {
                    return "";
                }
                // In case a future version of the file ever contains the literal, which would close our <script> early.
                return new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("</script", "<\\/script");
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }

    /** Replaces the core renderer for fenced code blocks, so a {@code ```mermaid} block becomes a diagram. */
    private static final class FencedCodeRenderer implements NodeRenderer {
        private final HtmlWriter html;
        private final boolean[] mermaidFound;

        FencedCodeRenderer(HtmlNodeRendererContext context, boolean[] mermaidFound) {
            this.html = context.getWriter();
            this.mermaidFound = mermaidFound;
        }

        @Override
        public Set<Class<? extends Node>> getNodeTypes() {
            return Set.of(FencedCodeBlock.class);
        }

        @Override
        public void render(Node node) {
            FencedCodeBlock block = (FencedCodeBlock) node;
            String info = block.getInfo();
            String language = info == null || info.isBlank() ? "" : info.strip().split("\\s+", 2)[0];
            html.line();
            if ("mermaid".equalsIgnoreCase(language)) {
                mermaidFound[0] = true;
                html.tag("pre", Map.of("class", "mermaid"));
                html.text(block.getLiteral());
                html.tag("/pre");
            } else {
                html.tag("pre");
                html.tag("code", language.isEmpty() ? Map.of() : Map.of("class", "language-" + language));
                html.text(block.getLiteral());
                html.tag("/code");
                html.tag("/pre");
            }
            html.line();
        }
    }
}
