package com.javalens.fx.theme;

import com.javalens.ui.common.theme.ColorToken;
import com.javalens.ui.common.theme.ThemePalette;
import com.sun.glass.ui.Window;

import java.lang.invoke.MethodHandle;

/**
 * Gives the title bar and the frame of Windows the colours of the theme. The main window draws its
 * own bar ({@link WindowFrame}) and only needs the frame. Before Windows 11 only light or dark can
 * be chosen; where even that fails the colours stay those of Windows.
 */
public final class TitleBar {
    private static final int DARK_MODE = 20;
    private static final int BORDER_COLOUR = 34;
    private static final int CAPTION_COLOUR = 35;
    private static final int TEXT_COLOUR = 36;

    private static final Native NATIVE = Native.load();

    private TitleBar() {
    }

    /** Colours the bars of all windows that have one. FX thread, after the window is shown. */
    public static boolean paint(ThemePalette p) {
        if (NATIVE == null) {
            return false;
        }
        boolean done = false;
        for (Window w : Window.getWindows()) {
            if ((w.getStyleMask() & Window.TITLED) != 0 && w.getNativeWindow() != 0) {
                long id = w.getNativeWindow();
                done |= NATIVE.set(id, DARK_MODE, p.dark() ? 1 : 0);
                NATIVE.set(id, CAPTION_COLOUR, bgr(p.rgb(ColorToken.WINDOW_BG)));
                NATIVE.set(id, TEXT_COLOUR, bgr(p.rgb(ColorToken.TEXT)));
                NATIVE.set(id, BORDER_COLOUR, bgr(p.rgb(ColorToken.BORDER)));
            }
        }
        return done;
    }

    /** Windows keeps blue in the high byte and red in the low one. */
    static int bgr(int rgb) {
        return (rgb & 0xFF) << 16 | rgb & 0xFF00 | rgb >> 16 & 0xFF;
    }

    /** {@code DwmSetWindowAttribute} of dwmapi.dll. */
    private record Native(WindowsApi api, MethodHandle call, long memory) {

        static Native load() {
            WindowsApi api = WindowsApi.get();
            try {
                return api == null ? null : new Native(api,
                        api.function("dwmapi", "DwmSetWindowAttribute", int.class, long.class, int.class, long.class, int.class), api.allocate(4));
            } catch (ReflectiveOperationException | RuntimeException e) {
                return null;
            }
        }

        /** False when this Windows doesn't know the attribute. */
        boolean set(long window, int attribute, int v) {
            try {
                api.writeInt(memory, v);
                return (int) call.invokeExact(window, attribute, memory, 4) == 0;
            } catch (Throwable e) {
                return false;
            }
        }
    }
}
