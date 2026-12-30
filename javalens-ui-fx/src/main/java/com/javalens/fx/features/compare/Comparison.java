package com.javalens.fx.features.compare;

import com.javalens.api.vfs.Entry;
import com.javalens.fx.workbench.AboutFile;

/** A class to be compared. There is one tab for each. */
record Comparison(Entry entry) implements AboutFile {
}
