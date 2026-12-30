package com.javalens.ui.common.trace;

import com.javalens.core.StackTraces;
import com.javalens.core.StackTraces.Frame;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A stack trace: what was thrown, and what caused that.
 *
 * @param parts the exception itself, then each "Caused by" and "Suppressed" in the order of the text
 * @param text  the lines it was made from
 */
public record StackTrace(List<Part> parts, String text) {
    /**
     * One exception with its calls.
     *
     * @param heading what the text says above the calls, in one line
     * @param frames  the innermost call first
     * @param more    how many calls the text leaves out because they are the same as above
     */
    public record Part(String heading, List<Frame> frames, int more) {
        private static final Pattern PACKAGE = Pattern.compile("(?:[\\p{L}_$][\\p{L}\\d_$]*\\.)+(?=[\\p{Lu}])");

        /** The heading without package names: {@code IllegalStateException: Order has no items}. */
        public String shortHeading() {
            int message = heading.indexOf(": ", heading.startsWith("Caused by: ") ? 11 : heading.startsWith("Suppressed: ") ? 12 : 0);
            String type = message < 0 ? heading : heading.substring(0, message);
            return PACKAGE.matcher(type).replaceAll("") + (message < 0 ? "" : heading.substring(message));
        }
    }

    private static final Pattern THROWN = Pattern.compile("^(?:.*\\s)?(?:[\\w$]+\\.)+[\\w$]*(?:Exception|Error|Throwable|Fault|Death)\\b.*");
    private static final Pattern THREAD = Pattern.compile("^\"[^\"]+\".*");
    private static final Pattern NESTED = Pattern.compile("^\\s*(?:Caused by|Suppressed):.*");
    private static final Pattern MORE = Pattern.compile("^\\s*\\.\\.\\. (\\d+) (?:more|common frames omitted).*");
    private static final String NO_HEADING = "Stack trace";

    /** All traces in a text, such as a piece of a log file. Empty when it has none. */
    public static List<StackTrace> parse(String text) {
        // Logs in JSON have the line ends in writing.
        String t = text.contains("\\n\\tat ") || text.contains("\\n\tat ") ? text.replace("\\r", "").replace("\\n", "\n").replace("\\t", "\t") : text;
        Reader r = new Reader();
        t.lines().forEach(r::line);
        r.finish();
        return r.traces;
    }

    public String title() {
        return parts.get(0).shortHeading();
    }

    public int calls() {
        return parts.stream().mapToInt(p -> p.frames().size()).sum();
    }

    private static final class Reader {
        final List<StackTrace> traces = new ArrayList<>();
        private final List<Part> parts = new ArrayList<>();
        private final StringBuilder text = new StringBuilder();
        /** Lines that are the heading of what comes next, if calls follow. */
        private final List<String> waiting = new ArrayList<>();
        private List<Frame> frames;
        private int more;
        private String heading;
        private boolean nested;

        void line(String line) {
            List<Frame> here = StackTraces.parse(line);
            Matcher m = MORE.matcher(line);
            if (frames != null && (m.matches() || line.strip().startsWith("- "))) {
                more = m.matches() ? Integer.parseInt(m.group(1)) : more; // else a lock, in a thread dump
                text.append(line).append('\n');
            } else if (here.isEmpty()) {
                if (NESTED.matcher(line).matches()) {
                    waiting.clear();
                    nested = !parts.isEmpty() || frames != null;
                }
                if (!line.isBlank()) {
                    waiting.add(line);
                }
            } else {
                String before = line.substring(0, line.lastIndexOf("at ", here.get(0).start())).strip();
                if (!before.isEmpty()) {
                    waiting.add(before); // all of it in one line
                }
                if (!waiting.isEmpty() || frames == null) {
                    start();
                }
                frames.addAll(here);
                text.append(before.isEmpty() ? line : line.substring(line.indexOf(before) + before.length()).strip()).append('\n');
            }
        }

        private void start() {
            endPart();
            if (!nested) {
                endTrace();
            }
            // Of the lines above the calls, the last exception is the one; what follows it belongs to its message.
            int first = Math.max(0, waiting.size() - 1);
            for (int i = waiting.size() - 1; i >= 0; i--) {
                String l = waiting.get(i).strip();
                if (NESTED.matcher(l).matches() || THROWN.matcher(l).matches() || THREAD.matcher(l).matches()) {
                    first = i;
                    break;
                }
            }
            List<String> own = waiting.subList(first, waiting.size());
            heading = own.isEmpty() ? NO_HEADING : String.join(" ", own.stream().map(String::strip).toList());
            own.forEach(l -> text.append(l).append('\n'));
            waiting.clear();
            nested = false;
            frames = new ArrayList<>();
            more = 0;
        }

        private void endPart() {
            if (frames != null) {
                parts.add(new Part(heading, List.copyOf(frames), more));
                frames = null;
            }
        }

        private void endTrace() {
            if (!parts.isEmpty()) {
                traces.add(new StackTrace(List.copyOf(parts), text.toString()));
                parts.clear();
            }
            text.setLength(0);
        }

        void finish() {
            endPart();
            endTrace();
        }
    }
}
