package com.javalens.ui.editor;

import com.javalens.ui.theme.Palette;
import com.javalens.ui.theme.Theme;
import org.fife.ui.rsyntaxtextarea.AbstractTokenMakerFactory;
import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;
import org.fife.ui.rsyntaxtextarea.Style;
import org.fife.ui.rsyntaxtextarea.SyntaxScheme;
import org.fife.ui.rsyntaxtextarea.Token;
import org.fife.ui.rsyntaxtextarea.TokenMakerFactory;

import java.awt.Color;
import java.awt.Font;
import java.awt.event.MouseWheelEvent;

/**
 * A read-only {@link RSyntaxTextArea} styled from the current palette: IDE dark syntax colours,
 * JetBrains Mono, current-line highlight, occurrence marking, Ctrl+wheel zoom.
 */
public class CodeArea extends RSyntaxTextArea {
    public static final String STYLE_JAVA = "text/jl-java";
    public static final String STYLE_BYTECODE = "text/jl-bytecode";
    /** Marks a code-vision hint line; invisible, never part of real source text. */
    public static final char HINT_MARK = '​';

    static {
        AbstractTokenMakerFactory f = (AbstractTokenMakerFactory) TokenMakerFactory.getDefaultInstance();
        f.putMapping(STYLE_JAVA, JavaHintTokenMaker.class.getName());
        f.putMapping(STYLE_BYTECODE, BytecodeTokenMaker.class.getName());
        // Members, the import block and comment blocks fold; hint lines are comments and never start a fold.
        org.fife.ui.rsyntaxtextarea.folding.FoldParserManager.get().addFoldParserMapping(STYLE_JAVA,
                new org.fife.ui.rsyntaxtextarea.folding.CurlyFoldParser(true, true));
    }

    /** App shortcuts of the active keymap; the editor must not swallow them (RSTA binds Ctrl+K, Ctrl+D, …). */
    private static volatile java.util.Collection<javax.swing.KeyStroke> appShortcuts = java.util.List.of();

    /** Sets the app shortcuts every new editor gives way to. */
    public static void setAppShortcuts(java.util.Collection<javax.swing.KeyStroke> keys) {
        appShortcuts = java.util.List.copyOf(keys);
    }

    public CodeArea(String style) {
        setSyntaxEditingStyle(style);
        setEditable(false);
        setCodeFoldingEnabled(EditorPrefs.get().codeFolding());
        setAnimateBracketMatching(false);
        setAntiAliasingEnabled(true);
        setHighlightCurrentLine(true);
        setMarkOccurrences(true);
        setMarkOccurrencesDelay(250);
        setPaintMarkOccurrencesBorder(true);
        setFractionalFontMetricsEnabled(true);
        setTabSize(4);
        setBorder(com.javalens.ui.Ui.pad(4, 8, 4, 8));
        getCaret().setVisible(true);
        setHyperlinkForeground(Theme.p().link());
        applyTheme();
        Theme.bind(this, this::applyTheme); // theme and zoom; dropped when the editor closes
        addMouseWheelListener(this::zoom);
        applyPrefs();
        com.javalens.ui.Channel.bind(this, this::applyPrefs, EditorPrefs.CHANNEL);
        // "none" unbinds a key at this level, so the window-level app action runs instead.
        for (javax.swing.KeyStroke k : appShortcuts) {
            getInputMap().put(k, "none");
        }
    }

    private void zoom(MouseWheelEvent e) {
        if (e.isControlDown()) {
            Theme.setEditorFontSize(Theme.editorFontSize() - e.getWheelRotation());
            e.consume();
        } else if (getParent() != null && getParent().getParent() != null) {
            getParent().getParent().dispatchEvent(javax.swing.SwingUtilities.convertMouseEvent(this, e, getParent().getParent()));
        }
    }

    /** The app shows its own editor menu (see SourceView#onContextMenu); no generic text menu. */
    @Override
    protected javax.swing.JPopupMenu createPopupMenu() {
        return null;
    }

    /** False for panes that must keep source lines in step (Compare): never fold there. */
    private boolean foldingAllowed = true;

    public void disallowFolding() {
        foldingAllowed = false;
        setCodeFoldingEnabled(false);
    }

    /** Applies the editor preferences: folding, indent guides, bracket pairs. */
    public void applyPrefs() {
        com.javalens.ui.common.editor.EditorPrefs prefs = EditorPrefs.get();
        boolean fold = foldingAllowed && prefs.codeFolding();
        if (isCodeFoldingEnabled() != fold) {
            setCodeFoldingEnabled(fold);
        }
        setPaintTabLines(prefs.indentGuides());
        setPaintMatchedBracketPair(prefs.bracketPairs());
    }

    public void applyTheme() {
        Palette p = Theme.p();
        Font font = Theme.codeFont();
        setFont(font);
        setBackground(p.editorBg());
        setForeground(p.synDefault());
        setCaretColor(p.text());
        setCurrentLineHighlightColor(p.synCurrentLine());
        setSelectionColor(p.synSelection());
        setSelectedTextColor(null);
        setUseSelectedTextColor(false);
        setMarkOccurrencesColor(p.synMarkOccurrence());
        // Find "mark all": without this RSTA paints bright yellow under light syntax colours,
        // which made every highlighted match unreadable in the dark themes.
        setMarkAllHighlightColor(p.synFindMatch());
        setMatchedBracketBGColor(p.synMarkOccurrence());
        setMatchedBracketBorderColor(p.accent());
        setTabLineColor(p.synTabLine());
        setHyperlinkForeground(p.link());

        SyntaxScheme s = (SyntaxScheme) getSyntaxScheme().clone();
        for (int i = 0; i < s.getStyleCount(); i++) {
            Style st = s.getStyle(i);
            if (st != null) {
                st.foreground = p.synDefault();
                st.background = null;
                st.font = font;
                st.underline = false;
            }
        }
        set(s, Token.RESERVED_WORD, p.synKeyword(), font);
        set(s, Token.RESERVED_WORD_2, p.synKeyword(), font);
        set(s, Token.DATA_TYPE, p.synKeyword(), font);
        set(s, Token.LITERAL_BOOLEAN, p.synKeyword(), font);
        set(s, Token.LITERAL_STRING_DOUBLE_QUOTE, p.synString(), font);
        set(s, Token.LITERAL_CHAR, p.synString(), font);
        set(s, Token.LITERAL_BACKQUOTE, p.synString(), font);
        set(s, Token.LITERAL_NUMBER_DECIMAL_INT, p.synNumber(), font);
        set(s, Token.LITERAL_NUMBER_FLOAT, p.synNumber(), font);
        set(s, Token.LITERAL_NUMBER_HEXADECIMAL, p.synNumber(), font);
        set(s, Token.COMMENT_EOL, p.synComment(), font.deriveFont(Font.ITALIC));
        set(s, Token.COMMENT_MULTILINE, p.synComment(), font.deriveFont(Font.ITALIC));
        set(s, Token.COMMENT_DOCUMENTATION, p.synComment(), font.deriveFont(Font.ITALIC));
        set(s, Token.COMMENT_KEYWORD, p.synComment(), font.deriveFont(Font.ITALIC));
        set(s, Token.COMMENT_MARKUP, p.synHint(), Theme.uiFont(Font.ITALIC, font.getSize() - 1f));
        set(s, Token.ANNOTATION, p.synAnnotation(), font);
        set(s, Token.FUNCTION, p.synMethodDecl(), font);
        set(s, Token.VARIABLE, p.synField(), font);
        set(s, Token.PREPROCESSOR, p.textMuted(), font);
        set(s, Token.MARKUP_TAG_NAME, p.synKeyword(), font);
        set(s, Token.MARKUP_TAG_ATTRIBUTE, p.synField(), font);
        set(s, Token.MARKUP_TAG_ATTRIBUTE_VALUE, p.synString(), font);
        set(s, Token.MARKUP_TAG_DELIMITER, p.textMuted(), font);
        set(s, Token.OPERATOR, p.synDefault(), font);
        set(s, Token.SEPARATOR, p.synDefault(), font);
        set(s, Token.IDENTIFIER, p.synDefault(), font);
        set(s, Token.ERROR_IDENTIFIER, p.synDefault(), font);
        set(s, Token.ERROR_STRING_DOUBLE, p.synString(), font);
        setSyntaxScheme(s);
        revalidate();
        repaint();
    }

    private static void set(SyntaxScheme s, int type, Color fg, Font f) {
        Style st = s.getStyle(type);
        if (st == null) {
            st = new Style();
            s.setStyle(type, st);
        }
        st.foreground = fg;
        st.font = f;
    }
}
