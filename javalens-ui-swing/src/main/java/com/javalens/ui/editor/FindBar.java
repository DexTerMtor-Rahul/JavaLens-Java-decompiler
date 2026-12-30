package com.javalens.ui.editor;

import com.formdev.flatlaf.FlatClientProperties;
import com.javalens.core.Settings;
import com.javalens.ui.Ui;
import com.javalens.ui.common.text.TextFinder;
import com.javalens.ui.icons.Icons;
import com.javalens.ui.theme.Theme;
import org.fife.ui.rsyntaxtextarea.DocumentRange;

import javax.swing.AbstractAction;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.KeyStroke;
import javax.swing.Timer;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import java.util.regex.PatternSyntaxException;

/**
 * Ctrl+F: find in the editor in front. Searches the source text (never the code-vision hint
 * lines), marks every match, shows "3 of 17", and offers match case, whole word and regular
 * expression toggles. F3 / Shift+F3 step through matches even when the bar is closed. Follows tab
 * switches and re-runs when the text changes.
 */
public final class FindBar extends JPanel {
    private final JTextField field = new JTextField(26);
    private final JToggleButton matchCase = toggle("case-sensitive", "Match case (Alt+C)");
    private final JToggleButton wholeWord = toggle("whole-word", "Whole words (Alt+W)");
    private final JToggleButton regex = toggle("regex", "Regular expression (Alt+X)");
    private final JLabel count = Ui.muted("");
    private final Supplier<SourceView> views;
    private final Timer debounce;
    /** The view the current marks belong to. */
    private SourceView target;
    private final SourceView.ViewListener contentListener = new SourceView.ViewListener() {
        @Override
        public void contentChanged() {
            if (isVisible()) {
                debounce.restart();
            }
        }
    };
    private final TextFinder finder = new TextFinder();

    public FindBar(Supplier<SourceView> views, Settings settings, Runnable saveSettings) {
        super(new BorderLayout());
        this.views = views;
        setBorder(javax.swing.BorderFactory.createCompoundBorder(Ui.bottomLine(), Ui.pad(5, 10, 5, 8)));
        matchCase.setSelected(settings.findMatchCase);
        wholeWord.setSelected(settings.findWholeWord);
        regex.setSelected(settings.findRegex);
        field.putClientProperty(FlatClientProperties.TEXT_FIELD_LEADING_ICON, Icons.get("search", Icons.Tone.MUTED));
        field.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Find");
        JPanel toggles = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        toggles.setOpaque(false);
        toggles.add(matchCase);
        toggles.add(wholeWord);
        toggles.add(regex);
        field.putClientProperty(FlatClientProperties.TEXT_FIELD_TRAILING_COMPONENT, toggles);
        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        left.setOpaque(false);
        left.add(field);
        count.setFont(Theme.uiFont(Font.PLAIN, Theme.FONT_CAPTION));
        count.setPreferredSize(new Dimension(96, 20));
        left.add(count);
        left.add(Ui.toolButton("arrow-up", "Previous match (Shift+F3, Shift+Enter)", this::previous));
        left.add(Ui.toolButton("arrow-down", "Next match (F3, Enter)", this::next));
        add(left, BorderLayout.WEST);
        add(Ui.toolButton("close", "Close (Escape)", this::close), BorderLayout.EAST);
        debounce = new Timer(120, e -> search(true));
        debounce.setRepeats(false);
        field.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                debounce.restart();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                debounce.restart();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                debounce.restart();
            }
        });
        for (JToggleButton t : new JToggleButton[]{matchCase, wholeWord, regex}) {
            t.addActionListener(e -> {
                settings.findMatchCase = matchCase.isSelected();
                settings.findWholeWord = wholeWord.isSelected();
                settings.findRegex = regex.isSelected();
                saveSettings.run();
                search(true);
            });
        }
        bind(KeyEvent.VK_ENTER, 0, this::next);
        bind(KeyEvent.VK_ENTER, KeyEvent.SHIFT_DOWN_MASK, this::previous);
        bind(KeyEvent.VK_ESCAPE, 0, this::close);
        bind(KeyEvent.VK_C, KeyEvent.ALT_DOWN_MASK, matchCase::doClick);
        bind(KeyEvent.VK_W, KeyEvent.ALT_DOWN_MASK, wholeWord::doClick);
        bind(KeyEvent.VK_X, KeyEvent.ALT_DOWN_MASK, regex::doClick);
        setVisible(false);
    }

    private static JToggleButton toggle(String icon, String tooltip) {
        JToggleButton b = new JToggleButton(Icons.get(icon));
        b.setSelectedIcon(Icons.get(icon, Icons.Tone.ACTIVE));
        b.putClientProperty(FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
        b.putClientProperty(FlatClientProperties.STYLE, "toolbar.selectedBackground: $List.selectionBackground");
        b.setMargin(new java.awt.Insets(1, 2, 1, 2));
        b.setFocusable(false);
        b.setToolTipText(tooltip);
        return b;
    }

    private void bind(int key, int mods, Runnable r) {
        String id = "fb-" + key + "-" + mods;
        field.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(key, mods), id);
        field.getActionMap().put(id, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                r.run();
            }
        });
    }

    public void open(String initial) {
        setVisible(true);
        if (initial != null && !initial.isBlank() && !initial.contains("\n")) {
            field.setText(initial);
        }
        field.selectAll();
        field.requestFocusInWindow();
        revalidate();
        startAtCaret();
        search(true);
    }

    /** F3: next match; opens the bar when there is nothing to search for yet. */
    public void next() {
        step(true);
    }

    /** Shift+F3: previous match. */
    public void previous() {
        step(false);
    }

    private void step(boolean forward) {
        if (field.getText().isEmpty()) {
            open(null);
            return;
        }
        if (views.get() != target || finder.matches().size() == 0) {
            search(false);
        }
        if (target != null && finder.step(forward)) {
            showCurrent();
        }
    }

    /** Searching begins where the selection or the caret is, not at the start of the file. */
    private void startAtCaret() {
        SourceView v = views.get();
        if (v != null) {
            finder.startAt(Math.max(0, v.toSourceOffset(Math.min(v.area().getSelectionStart(), v.area().getCaretPosition()))));
        }
    }

    private void showCurrent() {
        target.select(finder.start(), finder.end());
        updateCount(null);
    }

    /** The editor in front changed: move the marks there. */
    public void retarget() {
        SourceView v = views.get();
        if (v == target) {
            return;
        }
        clearMarks();
        if (isVisible()) {
            startAtCaret();
            search(false);
        }
    }

    private void clearMarks() {
        if (target != null) {
            target.clearSearchMarks();
            target.removeViewListener(contentListener);
            target = null;
        }
        finder.clear();
    }

    private void close() {
        SourceView v = target;
        clearMarks();
        count.setText("");
        setVisible(false);
        revalidate();
        if (v != null) {
            v.area().requestFocusInWindow();
        }
    }

    /** Finds every match in the view in front and marks them; {@code jump} selects the first one from the caret. */
    private void search(boolean jump) {
        SourceView v = views.get();
        if (v != target) {
            clearMarks();
            target = v;
            if (v != null) {
                v.addViewListener(contentListener);
            }
        }
        if (v == null) {
            count.setText("");
            return;
        }
        String text = field.getText();
        if (text.isEmpty()) {
            v.clearSearchMarks();
            finder.clear();
            count.setText("");
            return;
        }
        TextFinder.Matches found;
        try {
            found = TextFinder.find(v.source(), new TextFinder.Query(text, matchCase.isSelected(), wholeWord.isSelected(), regex.isSelected()), () -> false);
        } catch (PatternSyntaxException e) {
            v.clearSearchMarks();
            finder.clear();
            updateCount("Invalid pattern");
            return;
        }
        finder.show(found, jump);
        List<DocumentRange> ranges = new ArrayList<>(found.size());
        for (int i = 0; i < found.size(); i++) {
            ranges.add(new DocumentRange(v.toDisplayOffset(found.starts()[i]), v.toDisplayOffset(found.ends()[i])));
        }
        // RSTA's markAll(List) only adds highlights: clear the previous search's marks first, or every
        // keystroke ("d", "da", "das"…) leaves its partial matches highlighted.
        v.clearSearchMarks();
        v.area().markAll(ranges);
        if (finder.current() >= 0) {
            showCurrent();
        } else {
            updateCount(null);
        }
    }

    private void updateCount(String error) {
        if (error != null) {
            count.setForeground(Theme.p().errorFg());
            count.setText(error);
            return;
        }
        count.setForeground(Theme.p().textMuted());
        count.setText(field.getText().isEmpty() ? "" : finder.summary());
    }
}
