package com.javalens.ui.common.platform;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.time.LocalTime;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;

/**
 * Everything JavaLens tells the user without asking something. Each message goes to the log; how
 * loud it is besides that depends on whether the user has to know now. May be used from any thread.
 */
public final class Messages {
    /** How a message is meant. */
    public enum Level { INFO, SUCCESS, WARNING, ERROR }

    /**
     * A line of the log.
     *
     * @param details stack trace or more text, or null
     */
    public record Entry(LocalTime time, Level level, String text, String details) {
    }

    /** What the user can do about a message, for example "Show in Explorer". */
    public record Action(String label, Runnable run) {
    }

    /** Shows the messages; called on the UI thread. */
    public interface Listener {
        /** Quiet: a line in the status bar. */
        default void status(String text) {
        }

        /** Seen without looking for it: a short message over the window. {@code action} may be null. */
        default void toast(Level level, String text, Action action) {
        }

        default void logged(Entry e) {
        }

        default void cleared() {
        }
    }

    /** Lines the log keeps. */
    public static final int LIMIT = 400;

    private final Deque<Entry> log = new ArrayDeque<>();
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private final Executor ui;

    public Messages(Executor ui) {
        this.ui = ui;
    }

    public void add(Listener l) {
        listeners.add(l);
    }

    /** Something happened that the user expected: "FCUBS.ear opened". */
    public void status(String text) {
        log(Level.INFO, text, null);
        tell(l -> l.status(text));
    }

    /** A hint about the last key or click, for example why a command can't run. Not logged. */
    public void hint(String text) {
        tell(l -> l.status(text));
    }

    /** Something finished that the user may have stopped waiting for. */
    public void toast(Level level, String text, Action action) {
        toast(level, text, null, action);
    }

    /** @param details more for the log, or null */
    public void toast(Level level, String text, String details, Action action) {
        log(level, text, details);
        tell(l -> l.toast(level, text, action));
    }

    /** What the user asked for did not work. {@code cause} is kept in the log. */
    public void error(String text, Throwable cause) {
        log(Level.ERROR, text, cause == null ? null : trace(cause));
        tell(l -> l.toast(Level.ERROR, text, null));
    }

    /** Only for the log: a problem that stops nothing, such as one unreadable archive among many. */
    public void log(Level level, String text, String details) {
        Entry e = new Entry(LocalTime.now(), level, text, details);
        synchronized (log) {
            log.addLast(e);
            while (log.size() > LIMIT) {
                log.removeFirst();
            }
        }
        tell(l -> l.logged(e));
    }

    /** The log so far, oldest first. */
    public List<Entry> entries() {
        synchronized (log) {
            return List.copyOf(log);
        }
    }

    public void clear() {
        synchronized (log) {
            log.clear();
        }
        tell(Listener::cleared);
    }

    private void tell(java.util.function.Consumer<Listener> what) {
        ui.execute(() -> listeners.forEach(what));
    }

    /** The reason in words: the message of the first cause that has one. */
    public static String reason(Throwable t) {
        Throwable c = t;
        while ((c instanceof java.util.concurrent.CompletionException || c instanceof java.util.concurrent.ExecutionException)
                && c.getCause() != null) {
            c = c.getCause();
        }
        if (c instanceof java.nio.file.NoSuchFileException || c instanceof java.io.FileNotFoundException) {
            return "The file does not exist";
        }
        if (c instanceof java.nio.file.AccessDeniedException) {
            return "Windows does not allow access to it";
        }
        if (c instanceof java.nio.file.FileAlreadyExistsException) {
            return "A file with the name of the folder is in the way";
        }
        return c.getMessage() == null || c.getMessage().isBlank() ? c.getClass().getSimpleName() : c.getMessage();
    }

    public static String trace(Throwable t) {
        StringWriter w = new StringWriter();
        t.printStackTrace(new PrintWriter(w));
        return w.toString().replace("\r", "");
    }
}
