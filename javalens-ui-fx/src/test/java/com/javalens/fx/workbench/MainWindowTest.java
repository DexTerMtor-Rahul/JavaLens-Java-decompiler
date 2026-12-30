package com.javalens.fx.workbench;

import com.javalens.fx.Fx;
import com.javalens.ui.common.platform.Session;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MainWindowTest {
    private static Session.Window at(double x, double y, double width, double height) {
        Session.Window w = new Session.Window();
        w.x = x;
        w.y = y;
        w.width = width;
        w.height = height;
        return w;
    }

    /** A screen that was unplugged since, or a file edited by hand, must not hide the window. */
    @Test
    void aWindowOpensWhereItCanBeReached() {
        Fx.run(() -> {
            assertThat(MainWindow.isOnScreen(at(10, 10, 1000, 700))).isTrue();
            assertThat(MainWindow.isOnScreen(at(9000, 10, 1000, 700))).as("beside every screen").isFalse();
            assertThat(MainWindow.isOnScreen(at(10, -3000, 1000, 700))).as("above every screen").isFalse();
            assertThat(MainWindow.isOnScreen(at(10, 10, 0, 0))).as("never saved").isFalse();
        });
    }
}
