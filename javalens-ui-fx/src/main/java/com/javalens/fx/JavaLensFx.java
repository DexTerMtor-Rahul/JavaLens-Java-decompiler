package com.javalens.fx;

import com.javalens.core.JavaLens;
import com.javalens.core.JavaLensHome;
import com.javalens.fx.dev.DemoScript;
import com.javalens.fx.features.appearance.AppearanceContribution;
import com.javalens.fx.features.archives.ArchivesContribution;
import com.javalens.fx.features.bookmarks.BookmarksContribution;
import com.javalens.fx.features.calltrace.CallTraceContribution;
import com.javalens.fx.features.compare.CompareContribution;
import com.javalens.fx.features.editor.EditorContribution;
import com.javalens.fx.features.export.ExportContribution;
import com.javalens.fx.features.help.HelpContribution;
import com.javalens.fx.features.hierarchy.HierarchyContribution;
import com.javalens.fx.features.log.LogContribution;
import com.javalens.fx.features.project.ProjectContribution;
import com.javalens.fx.features.search.SearchContribution;
import com.javalens.fx.features.settings.SettingsContribution;
import com.javalens.fx.features.structure.StructureContribution;
import com.javalens.fx.features.traces.TracesContribution;
import com.javalens.fx.theme.AppTheme;
import com.javalens.fx.workbench.Contribution;
import com.javalens.fx.workbench.Workbench;
import com.javalens.ui.common.platform.Messages;
import com.javalens.ui.common.platform.Services;
import com.javalens.ui.common.platform.SingleInstance;
import com.javalens.ui.common.theme.ThemePalette;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.stage.Stage;

import java.util.List;

/** Puts the application together: engine, services, workbench and the list of features. */
public final class JavaLensFx extends Application {
    /** Set before the start; null when this window is only for itself. */
    static SingleInstance instance;

    private JavaLens lens;

    /** All features. The order decides the order of the views and status segments. */
    static List<Contribution> features() {
        return List.of(new ArchivesContribution(), new ProjectContribution(), new BookmarksContribution(), new StructureContribution(), new HierarchyContribution(), new CallTraceContribution(), new CompareContribution(),
                new SearchContribution(), new ExportContribution(), new TracesContribution(), new LogContribution(), new EditorContribution(), new AppearanceContribution(), new SettingsContribution(), new HelpContribution());
    }

    @Override
    public void init() {
        lens = new JavaLens(JavaLensHome.defaultHome(), true); // not on the FX thread: it reads the settings and plugins
    }

    @Override
    public void start(Stage stage) {
        Platform.setImplicitExit(false); // the workbench decides when it ends
        AppTheme.apply(ThemePalette.byName(lens.settings().theme), lens.settings().compactRows, lens.settings().softText);
        Services services = Services.of(lens, Platform::runLater);
        Thread.currentThread().setUncaughtExceptionHandler((t, e) -> {
            e.printStackTrace();
            services.messages().error("Something went wrong: " + Messages.reason(e), e);
        });
        Workbench w = new Workbench(services, features());
        w.show(stage, () -> Shutdown.exit(stage, lens));
        w.openFiles(Main.files(getParameters().getRaw()));
        if (instance != null) {
            instance.listen(files -> Platform.runLater(() -> w.openFromOutside(files)));
        }
        DemoScript.install(w);
    }
}
