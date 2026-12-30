package com.javalens.ui.common.markdown;

import com.javalens.ui.common.theme.ThemePalette;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MarkdownHtmlTest {
    @Test
    void rendersBasicMarkdown() {
        String html = MarkdownHtml.render("# Title\n\nSome *text*.", ThemePalette.LIGHT);
        assertThat(html).contains("<h1>Title</h1>").contains("<em>text</em>");
    }

    @Test
    void mermaidFenceBecomesADiagramAndPullsInTheScript() {
        String html = MarkdownHtml.render("```mermaid\ngraph TD; A-->B;\n```", ThemePalette.DARK);
        assertThat(html).contains("<pre class=\"mermaid\">graph TD; A--&gt;B;\n</pre>");
        assertThat(html).contains("mermaid.initialize").contains("theme:'dark'");
    }

    @Test
    void anOrdinaryFenceStaysPlainCodeAndSkipsTheScript() {
        String html = MarkdownHtml.render("```java\nclass A {}\n```", ThemePalette.LIGHT);
        assertThat(html).contains("<pre><code class=\"language-java\">class A {}\n</code></pre>");
        assertThat(html).doesNotContain("mermaid.initialize");
    }

    @Test
    void rawHtmlInTheSourceIsShownNotRun() {
        String html = MarkdownHtml.render("<script>alert(1)</script>", ThemePalette.LIGHT);
        assertThat(html).doesNotContain("<script>alert(1)</script>");
        assertThat(html).contains("&lt;script&gt;").contains("alert(1)");
    }

    @Test
    void aJavascriptLinkIsSanitized() {
        String html = MarkdownHtml.render("[click](javascript:alert(1))", ThemePalette.LIGHT);
        assertThat(html).doesNotContain("javascript:");
    }
}
