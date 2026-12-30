package com.javalens.ui;

import javax.swing.JFileChooser;
import javax.swing.filechooser.FileFilter;
import java.io.File;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** The shared file types as filters of Swing's Open dialog. "All supported" is selected; folders always show. */
final class OpenFilters {
    private OpenFilters() {
    }

    static void install(JFileChooser fc) {
        List<FileFilter> filters = com.javalens.ui.common.platform.OpenFilters.all().stream()
                .map(f -> filter(f.text(), Set.copyOf(f.extensions()))).toList();
        fc.setAcceptAllFileFilterUsed(false);
        filters.forEach(fc::addChoosableFileFilter);
        fc.setAcceptAllFileFilterUsed(true);
        fc.setFileFilter(filters.get(0));
    }

    private static FileFilter filter(String text, Set<String> extensions) {
        return new FileFilter() {
            @Override
            public boolean accept(File f) {
                if (f.isDirectory()) {
                    return true;
                }
                String n = f.getName().toLowerCase(Locale.ROOT);
                int dot = n.lastIndexOf('.');
                return dot >= 0 && extensions.contains(n.substring(dot + 1));
            }

            @Override
            public String getDescription() {
                return text;
            }
        };
    }
}
