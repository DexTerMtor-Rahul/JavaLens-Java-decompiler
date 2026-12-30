package com.javalens.fx.features.bookmarks;

import com.javalens.fx.workbench.Contribution;
import com.javalens.fx.workbench.Workbench;
import com.javalens.ui.common.platform.Dock;
import com.javalens.ui.common.platform.Layout;

/** The lines the user has marked, in all archives. */
public final class BookmarksContribution implements Contribution {
    @Override
    public void contribute(Workbench w) {
        w.addView(new Layout.View("tw.bookmarks", "Bookmarks", "bookmark", Dock.LEFT, false), () -> new BookmarksView(w));
    }
}
