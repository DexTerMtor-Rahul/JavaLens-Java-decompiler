package com.javalens.fx.features.log;

import com.javalens.fx.workbench.Contribution;
import com.javalens.fx.workbench.Workbench;
import com.javalens.ui.common.platform.Dock;
import com.javalens.ui.common.platform.Layout;

/** The messages of this session. */
public final class LogContribution implements Contribution {
    @Override
    public void contribute(Workbench w) {
        w.addView(new Layout.View("tw.log", "Log", "log", Dock.BOTTOM, false), () -> new LogView(w));
    }
}
