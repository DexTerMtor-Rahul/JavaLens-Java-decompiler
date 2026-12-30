package com.javalens.fx.theme;

import com.sun.glass.ui.Application;
import com.sun.javafx.stage.WindowHelper;
import javafx.application.Platform;
import javafx.collections.ListChangeListener;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * Takes the title bar of Windows away, so the application can draw its own in that place. The
 * window stays a normal one for Windows: its shadow, moving, snapping, resizing, the layouts over
 * the maximize button and the menu of the window all come from Windows, because it is told which
 * {@link Part} of the title bar is where.
 */
public final class WindowFrame {
    private static final int GWLP_WNDPROC = -4;
    /** SWP_NOSIZE | SWP_NOMOVE | SWP_NOZORDER | SWP_NOACTIVATE | SWP_FRAMECHANGED */
    private static final int FRAME_CHANGED = 0x1 | 0x2 | 0x4 | 0x10 | 0x20;
    private static final int TME_LEAVE_NONCLIENT = 0x2 | 0x10;

    private static final int WM_NCCALCSIZE = 0x83;
    private static final int WM_NCHITTEST = 0x84;
    private static final int WM_NCMOUSEMOVE = 0xA0;
    private static final int WM_NCLBUTTONDOWN = 0xA1;
    private static final int WM_NCLBUTTONUP = 0xA2;
    private static final int WM_NCLBUTTONDBLCLK = 0xA3;
    private static final int WM_NCRBUTTONDOWN = 0xA4;
    private static final int WM_NCRBUTTONUP = 0xA5;
    private static final int WM_SYSCOMMAND = 0x112;
    private static final int WM_MOUSEMOVE = 0x200;
    private static final int WM_NCMOUSELEAVE = 0x2A2;

    private static final int HTCLIENT = 1;
    private static final int HTTOP = 12;
    private static final int HTTOPLEFT = 13;
    private static final int HTTOPRIGHT = 14;
    private static final int SC_SIZE = 0xF000;
    private static final int SC_MOVE = 0xF010;
    private static final int SC_MAXIMIZE = 0xF030;
    private static final int SC_CLOSE = 0xF060;
    private static final int SC_RESTORE = 0xF120;
    private static final int TPM_RETURNCMD = 0x100;

    /** How far below its upper edge the window can be resized, in pixels at 100% scaling. */
    private static final int EDGE = 4;

    /** What a place in the title bar is for Windows. */
    public enum Part {
        /** The application takes care of the mouse itself. */
        CONTENT(HTCLIENT),
        /** The window is moved here; a double-click maximizes it, a right-click opens its menu. */
        CAPTION(2),
        /** The icon: a click opens the menu of the window, a double-click closes it. */
        ICON(3),
        MINIMIZE(8), MAXIMIZE(9), CLOSE(20);

        private final int code;

        Part(int code) {
            this.code = code;
        }

        public boolean isButton() {
            return this == MINIMIZE || this == MAXIMIZE || this == CLOSE;
        }

        private static Part of(long code) {
            for (Part p : values()) {
                if (p.code == code) {
                    return p;
                }
            }
            return CONTENT;
        }
    }

    /** The title bar the application draws. All calls come on the FX thread. */
    public interface Bar {
        /** What is at a point of the scene. */
        Part partAt(double x, double y);

        /** The menu of the window opens below the bar when the icon is clicked. */
        double height();

        /** The button the mouse is over and whether it is held down on it; {@link Part#CONTENT} for none. */
        void mouse(Part button, boolean down);

        /** A button was clicked. */
        void click(Part button);
    }

    private static WindowFrame installed;

    private final WindowsApi api;
    private final Stage stage;
    private final Bar bar;
    private final MethodHandle callNext;
    private final MethodHandle isZoomed;
    private final MethodHandle toClient;
    private final MethodHandle clientRect;
    private final MethodHandle track;
    private final MethodHandle toScreen;
    private final MethodHandle systemMenu;
    private final MethodHandle enableItem;
    private final MethodHandle defaultItem;
    private final MethodHandle showMenu;
    private final MethodHandle post;
    private final long scratch;
    private long next;
    private Part over = Part.CONTENT;
    private Part down = Part.CONTENT;

    private WindowFrame(WindowsApi api, Stage stage, Bar bar) throws ReflectiveOperationException {
        this.api = api;
        this.stage = stage;
        this.bar = bar;
        callNext = api.function("user32", "CallWindowProcW", long.class, long.class, long.class, int.class, long.class, long.class);
        isZoomed = api.function("user32", "IsZoomed", int.class, long.class);
        toClient = api.function("user32", "ScreenToClient", int.class, long.class, long.class);
        clientRect = api.function("user32", "GetClientRect", int.class, long.class, long.class);
        track = api.function("user32", "TrackMouseEvent", int.class, long.class);
        toScreen = api.function("user32", "ClientToScreen", int.class, long.class, long.class);
        systemMenu = api.function("user32", "GetSystemMenu", long.class, long.class, int.class);
        enableItem = api.function("user32", "EnableMenuItem", int.class, long.class, int.class, int.class);
        defaultItem = api.function("user32", "SetMenuDefaultItem", int.class, long.class, int.class, int.class);
        showMenu = api.function("user32", "TrackPopupMenu", int.class, long.class, int.class, int.class, int.class, int.class, long.class, long.class);
        post = api.function("user32", "PostMessageW", int.class, long.class, int.class, long.class, long.class);
        scratch = api.allocate(32);
    }

    /** False on other systems and in tests that draw into memory: the window keeps the title bar it has. */
    public static boolean isSupported() {
        return WindowsApi.get() != null && Application.GetApplication() != null
                && Application.GetApplication().getClass().getSimpleName().equals("WinApplication");
    }

    /**
     * Takes the title bar away as soon as the window exists and before it can be seen. Call it before
     * the window is shown.
     *
     * @param failed runs when Windows refuses, and the window keeps its title bar
     */
    public static void install(Stage stage, Bar bar, Runnable failed) {
        Window.getWindows().addListener(new ListChangeListener<>() {
            @Override
            public void onChanged(Change<? extends Window> c) {
                if (!c.getList().contains(stage)) {
                    return;
                }
                Window.getWindows().removeListener(this);
                try {
                    WindowFrame f = new WindowFrame(WindowsApi.get(), stage, bar);
                    f.takeOver(WindowHelper.getPeer(stage).getRawHandle());
                } catch (Throwable e) {
                    installed = null;
                    failed.run();
                }
            }
        });
    }

    private void takeOver(long window) throws Throwable {
        MethodHandle message = MethodHandles.lookup().findStatic(WindowFrame.class, "message",
                MethodType.methodType(long.class, long.class, int.class, long.class, long.class));
        MethodHandle replace = api.function("user32", "SetWindowLongPtrW", long.class, long.class, int.class, long.class);
        MethodHandle place = api.function("user32", "SetWindowPos", int.class, long.class, long.class, int.class, int.class, int.class, int.class, int.class);
        installed = this;
        next = (long) replace.invokeExact(window, GWLP_WNDPROC, api.callback(message));
        if (next == 0) {
            throw new IllegalStateException("Windows keeps the title bar");
        }
        int done = (int) place.invokeExact(window, 0L, 0, 0, 0, 0, FRAME_CHANGED);
    }

    /** Windows calls this for everything that happens to the window. */
    private static long message(long window, int message, long w, long l) {
        WindowFrame f = installed;
        try {
            return f.handle(window, message, w, l);
        } catch (Throwable e) {
            return f.pass(window, message, w, l); // an error must not get back to Windows, it would end the program
        }
    }

    private long pass(long window, int message, long w, long l) {
        try {
            return (long) callNext.invokeExact(next, window, message, w, l);
        } catch (Throwable e) {
            return 0;
        }
    }

    private long handle(long window, int message, long w, long l) throws Throwable {
        switch (message) {
            case WM_NCCALCSIZE -> {
                return withoutTitle(window, w, l);
            }
            case WM_NCHITTEST -> {
                long found = pass(window, message, w, l);
                return found == HTCLIENT && !stage.isFullScreen() ? codeAt(window, (short) l, (short) (l >> 16)) : found;
            }
            case WM_NCMOUSEMOVE -> {
                Part p = Part.of(w);
                mouse(p.isButton() ? p : Part.CONTENT, down);
                if (p.isButton()) {
                    tellWhenLeft(window);
                }
            }
            case WM_NCMOUSELEAVE, WM_MOUSEMOVE -> mouse(Part.CONTENT, Part.CONTENT);
            case WM_NCLBUTTONDOWN, WM_NCLBUTTONDBLCLK -> {
                Part p = Part.of(w);
                if (p.isButton()) {
                    mouse(p, p);
                    return pass(window, message, HTCLIENT, l); // closes open menus; Windows itself would draw an old button
                }
                if (p == Part.ICON && message == WM_NCLBUTTONDOWN) {
                    pass(window, message, HTCLIENT, l);
                    api.writeInt(scratch, 0);
                    api.writeInt(scratch + 4, (int) (bar.height() * stage.getOutputScaleY()));
                    int done = (int) toScreen.invokeExact(window, scratch);
                    openMenu(window, api.readInt(scratch), api.readInt(scratch + 4));
                    return 0;
                }
            }
            case WM_NCLBUTTONUP -> {
                Part p = Part.of(w);
                boolean clicked = p.isButton() && p == down;
                mouse(over, Part.CONTENT);
                if (clicked) {
                    Platform.runLater(() -> bar.click(p));
                }
                if (p.isButton()) {
                    return 0;
                }
            }
            case WM_NCRBUTTONDOWN -> {
                return pass(window, message, HTCLIENT, l); // for the title Windows would wait here for the button to come up
            }
            case WM_NCRBUTTONUP -> {
                if (Part.of(w) == Part.CAPTION || Part.of(w) == Part.ICON) {
                    openMenu(window, (short) l, (short) (l >> 16));
                    return 0;
                }
            }
            default -> {
            }
        }
        return pass(window, message, w, l);
    }

    /** The menu every window has: restore, move, size, minimize, maximize, close. */
    private void openMenu(long window, int screenX, int screenY) throws Throwable {
        boolean maximized = (int) isZoomed.invokeExact(window) != 0;
        long menu = (long) systemMenu.invokeExact(window, 0);
        enable(menu, SC_RESTORE, maximized);
        enable(menu, SC_MOVE, !maximized);
        enable(menu, SC_SIZE, !maximized);
        enable(menu, SC_MAXIMIZE, !maximized);
        int done = (int) defaultItem.invokeExact(menu, SC_CLOSE, 0);
        int chosen = (int) showMenu.invokeExact(menu, TPM_RETURNCMD, screenX, screenY, 0, window, 0L);
        if (chosen != 0) {
            done = (int) post.invokeExact(window, WM_SYSCOMMAND, (long) chosen, 0L);
        }
    }

    private void enable(long menu, int item, boolean on) throws Throwable {
        int before = (int) enableItem.invokeExact(menu, item, on ? 0 : 1);
    }

    private void mouse(Part nowOver, Part nowDown) {
        if (nowOver != over || nowDown != down) {
            over = nowOver;
            down = nowDown;
            bar.mouse(over, over != Part.CONTENT && over == down);
        }
    }

    /**
     * Windows works out the content of the window inside its frame; the upper edge is then put back
     * to that of the window. A maximized window is larger than the screen by the width of its frame.
     */
    private long withoutTitle(long window, long w, long l) throws Throwable {
        int top = api.readInt(l + 4);
        int bottom = api.readInt(l + 12);
        long result = pass(window, WM_NCCALCSIZE, w, l);
        int frame = bottom - api.readInt(l + 12);
        api.writeInt(l + 4, (int) isZoomed.invokeExact(window) != 0 ? top + frame : top);
        return result;
    }

    private int codeAt(long window, int screenX, int screenY) throws Throwable {
        api.writeInt(scratch, screenX);
        api.writeInt(scratch + 4, screenY);
        int done = (int) toClient.invokeExact(window, scratch);
        int x = api.readInt(scratch);
        int y = api.readInt(scratch + 4);
        double scale = stage.getOutputScaleX();
        if (y < EDGE * scale && (int) isZoomed.invokeExact(window) == 0) {
            done = (int) clientRect.invokeExact(window, scratch);
            return x < 2 * EDGE * scale ? HTTOPLEFT : x >= api.readInt(scratch + 8) - 2 * EDGE * scale ? HTTOPRIGHT : HTTOP;
        }
        return bar.partAt(x / scale, y / scale).code;
    }

    /** Without this Windows doesn't say when the mouse leaves the window from one of the buttons. */
    private void tellWhenLeft(long window) throws Throwable {
        api.writeInt(scratch, 24);
        api.writeInt(scratch + 4, TME_LEAVE_NONCLIENT);
        api.writeInt(scratch + 8, (int) window);
        api.writeInt(scratch + 12, (int) (window >> 32));
        api.writeInt(scratch + 16, 0);
        int done = (int) track.invokeExact(scratch);
    }
}
