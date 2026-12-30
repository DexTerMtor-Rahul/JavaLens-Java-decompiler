package com.javalens.fx.workbench;

import com.javalens.api.vfs.Entry;

/** What a tab shows when that is not a file itself but something about one. The tab goes when its archive is closed. */
public interface AboutFile {
    Entry entry();
}
