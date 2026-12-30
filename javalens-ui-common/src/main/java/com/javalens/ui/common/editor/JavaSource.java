package com.javalens.ui.common.editor;

import com.javalens.api.decompile.LineMap;
import com.javalens.api.vfs.Entry;
import com.javalens.core.SourceDocument;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A {@code .java} file in an archive or folder. It navigates like decompiled code. */
public final class JavaSource {
    private static final Pattern PACKAGE = Pattern.compile("^\\s*package\\s+([\\w.]+)\\s*;", Pattern.MULTILINE);
    private static final int HEAD = 65536;

    private JavaSource() {
    }

    /** The class a source file declares: its package line plus the file name. */
    public static String internalNameOf(String fileName, String content) {
        String simple = fileName.substring(fileName.lastIndexOf('/') + 1, fileName.length() - ".java".length());
        String head = content.length() > HEAD ? content.substring(0, HEAD) : content;
        Matcher m = PACKAGE.matcher(head.replaceAll("(?s)/\\*.*?\\*/", " ").replaceAll("//[^\\n]*", " "));
        return m.find() ? m.group(1).replace('.', '/') + "/" + simple : simple;
    }

    public static SourceDocument document(Entry e, String content) {
        return new SourceDocument(e.archive(), e, internalNameOf(e.path(), content), content, LineMap.EMPTY, "source", "Original source",
                0, false, List.of(), 0, true);
    }
}
