package com.javalens.ui.common.editor;

import com.javalens.core.Settings;
import com.javalens.core.SourceDocument;
import com.javalens.core.SourceService;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** What the bar over a class says. */
public final class ClassFacts {
    private static final Pattern TIMED_OUT = Pattern.compile("(.*) timed out after (\\d+) ms");

    private ClassFacts() {
    }

    /**
     * "Decompiled by Vineflower in 120 ms · class file v65 (Java 21)" or, when the chosen engine
     * couldn't do it, "CFR was used, because Vineflower took longer than 5 s · class file v65 (Java 21)".
     */
    public static String line(SourceDocument d) {
        String how = d.failures().isEmpty()
                ? (d.java() ? "Decompiled by " : "Disassembled by ") + d.engineName() + " " + (d.fromCache() ? "from cache" : "in " + d.millis() + " ms")
                : (d.java() ? d.engineName() + " was used" : "The bytecode is shown") + ", because " + reasons(d.failures());
        return how + " · class file v" + d.classMajor() + " (Java " + d.javaRelease() + ")";
    }

    /** True when an engine might manage the class if the user waits longer. */
    public static boolean needsTime(SourceDocument d) {
        return d.failures().stream().anyMatch(f -> {
            Matcher m = TIMED_OUT.matcher(f);
            return m.matches() ? Long.parseLong(m.group(2)) < SourceService.PATIENCE_MS : f.contains(" is still busy ");
        });
    }

    /** "Vineflower and CFR took longer than 5 s" from the notes of the decompile service. */
    static String reasons(List<String> failures) {
        List<String> parts = new ArrayList<>();
        Map<String, List<String>> slow = new LinkedHashMap<>();
        for (String f : failures) {
            Matcher m = TIMED_OUT.matcher(f);
            if (m.matches()) {
                slow.computeIfAbsent(m.group(2), k -> new ArrayList<>()).add(m.group(1));
            } else {
                parts.add(f);
            }
        }
        slow.forEach((ms, engines) -> parts.add(0, String.join(" and ", engines) + " took longer than "
                + BigDecimal.valueOf(Long.parseLong(ms), 3).stripTrailingZeros().toPlainString() + " s"));
        return String.join(" and ", parts);
    }

    /** The host that original sources come from, as people see it. */
    public static String host(Settings s) {
        return s.mavenRepository.replaceFirst("^https?://", "").replaceFirst("/.*", "");
    }
}
