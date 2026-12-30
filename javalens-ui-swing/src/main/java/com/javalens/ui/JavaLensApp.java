package com.javalens.ui;

import com.javalens.core.JavaLens;
import com.javalens.core.JavaLensHome;
import com.javalens.ui.common.platform.SingleInstance;
import com.javalens.ui.theme.Palette;
import com.javalens.ui.theme.Theme;

import javax.swing.SwingUtilities;
import java.nio.file.Path;
import java.util.Arrays;

/**
 * Desktop entry point. A second launch hands its files to the running window over a local
 * socket (single instance), as JD-GUI does.
 */
public final class JavaLensApp {
    private JavaLensApp() {
    }

    public static void main(String[] args) {
        System.setProperty("flatlaf.uiScale.allowScaleDown", "true");
        System.setProperty("awt.useSystemAAFontSettings", "on");
        JavaLensHome home = JavaLensHome.defaultHome();
        boolean newInstance = Boolean.getBoolean("javalens.newInstance");
        SingleInstance instance = new SingleInstance(home.root().resolve("instance.port"));
        if (!newInstance && instance.send(Arrays.stream(args).map(Path::of).toList())) {
            return;
        }
        JavaLens lens = new JavaLens(home, true);
        SwingUtilities.invokeLater(() -> {
            Theme.apply(Palette.byName(lens.settings().theme));
            Theme.setEditorFontSize(lens.settings().editorFontSize);
            com.javalens.ui.editor.EditorPrefs.update(lens.settings());
            MainFrame frame = new MainFrame(lens);
            DemoScript.install(frame);
            frame.setVisible(true);
            for (String a : args) {
                frame.openPath(Path.of(a));
            }
            if (!newInstance) {
                instance.listen(files -> SwingUtilities.invokeLater(() -> {
                    files.forEach(frame::openPath);
                    frame.toFront();
                    frame.requestFocus();
                }));
            }
        });
    }
}
