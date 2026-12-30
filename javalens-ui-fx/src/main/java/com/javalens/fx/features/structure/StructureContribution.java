package com.javalens.fx.features.structure;

import com.javalens.fx.workbench.Contribution;
import com.javalens.fx.workbench.Workbench;
import com.javalens.ui.common.platform.Dock;
import com.javalens.ui.common.platform.Layout;

/** What the class in front declares. */
public final class StructureContribution implements Contribution {
    @Override
    public void contribute(Workbench w) {
        w.addView(new Layout.View("tw.structure", "Structure", "structure", Dock.RIGHT, true), () -> new StructureView(w));
    }
}
