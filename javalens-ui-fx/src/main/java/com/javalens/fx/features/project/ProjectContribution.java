package com.javalens.fx.features.project;

import com.javalens.fx.workbench.Contribution;
import com.javalens.fx.workbench.Workbench;
import com.javalens.ui.common.platform.Command;
import com.javalens.ui.common.platform.Command.Menu;
import com.javalens.ui.common.platform.ContextKey;
import com.javalens.ui.common.platform.Dock;
import com.javalens.ui.common.platform.Layout;

/** The tree of open archives. */
public final class ProjectContribution implements Contribution {
    private ProjectView view;

    @Override
    public void contribute(Workbench w) {
        w.addView(new Layout.View("tw.project", "Project", "project", Dock.LEFT, true), () -> view = new ProjectView(w));
        w.services().commands().add(Command.of("selectInProject", "Select in Project", () -> {
            w.showView("tw.project");
            view.selectOpenedFile(true);
        }).icon("project").in(Menu.NAVIGATE, 40, 1).needs(ContextKey.FILE_OPEN));
    }
}
