package com.javalens.core;

import com.javalens.api.decompile.LineMap;
import com.javalens.api.vfs.Archive;
import com.javalens.api.vfs.Entry;

import java.util.List;

/**
 * Decompiled (or disassembled) text of one top-level class.
 *
 * @param archive      archive holding the class
 * @param entry        the outer class entry
 * @param internalName outer class internal name
 * @param text         source text
 * @param lineMap      output line → original line
 * @param engineId     engine that produced the text
 * @param engineName   engine display name
 * @param millis       decompile time (0 when cached)
 * @param fromCache    served from the decompile cache
 * @param failures     engines that failed before this one
 * @param classMajor   class-file major version
 * @param java         true for Java source, false for disassembly
 */
public record SourceDocument(Archive archive, Entry entry, String internalName, String text, LineMap lineMap,
                             String engineId, String engineName, long millis, boolean fromCache, List<String> failures,
                             int classMajor, boolean java) {

    public String simpleName() {
        return internalName.substring(internalName.lastIndexOf('/') + 1);
    }

    public String packageName() {
        int i = internalName.lastIndexOf('/');
        return i < 0 ? "" : internalName.substring(0, i).replace('/', '.');
    }

    /** Java release of the class file: 65 → 21. */
    public int javaRelease() {
        return classMajor >= 49 ? classMajor - 44 : 1;
    }

    public String[] lines() {
        return text.split("\n", -1);
    }
}
