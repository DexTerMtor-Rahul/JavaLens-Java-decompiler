package com.javalens.fx.components.code;

import com.javalens.ui.common.text.TokenKind;
import javafx.scene.paint.Color;

import java.util.Map;

/** The colours a {@link CodeView} paints with; made from the active palette. */
public record CodeColors(Color background, Color text, Map<TokenKind, Color> tokens, Color currentLine, Color selection,
                         Color lineNumber, Color lineNumberCurrent, Color lineNumberOriginal, Color indentGuide,
                         Color foldMark, Color hover, Color bookmark, Color link, Color caret, Color match, Color matchBorder,
                         Color occurrence, Color difference, Color border) {
}
