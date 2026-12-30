package com.javalens.ui.editor;

import com.javalens.core.Settings;
import com.javalens.ui.theme.Palette;
import com.javalens.ui.theme.Theme;
import org.fife.ui.rsyntaxtextarea.DocumentRange;
import org.junit.jupiter.api.Test;

import javax.swing.SwingUtilities;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** The find bar marks exactly the matches of the current text, never leftovers of earlier searches or hint lines. */
class FindBarTest {

    private static final String SOURCE = """
            class DashboardStatusService {
                DashboardUpdateRequest populate(CommonOutTxn commonOutTxn) {
                    DashboardUpdateRequest dashboardUpdateRequest = new DashboardUpdateRequest();
                    dashboardUpdateRequest.setEntityId(entityId);
                    dashboardUpdateRequest.setHostCode(commonOutTxn.getHostCode());
                    return dashboardUpdateRequest;
                }
            }
            """;

    private static List<String> marked(SourceView v) {
        List<String> out = new ArrayList<>();
        for (DocumentRange r : v.area().getMarkAllHighlightRanges()) {
            out.add(v.area().getText().substring(r.getStartOffset(), r.getEndOffset()));
        }
        return out;
    }

    @Test
    void typingNarrowsTheMarksInsteadOfPilingThemUp() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            Theme.apply(Palette.DARK);
            SourceView v = new SourceView(CodeArea.STYLE_JAVA);
            // A usage hint above the method must never be matched.
            v.setContent(SOURCE, List.of(new SourceView.Hint(2, "dashboardUpdateRequest · 3 usages", null)));
            FindBar bar = new FindBar(() -> v, new Settings(), () -> {
            });
            // Each keystroke searches again: the marks must always be those of the latest text.
            String q = "dashboardUpdateRequest";
            for (int i = 1; i <= q.length(); i++) {
                bar.open(q.substring(0, i));
            }
            List<String> marks = marked(v);
            assertThat(marks).hasSize(7).allSatisfy(m -> assertThat(m).isEqualToIgnoringCase(q));
            assertThat(String.join("", marks)).doesNotContain("Id").doesNotContain("Code");
        });
    }
}
