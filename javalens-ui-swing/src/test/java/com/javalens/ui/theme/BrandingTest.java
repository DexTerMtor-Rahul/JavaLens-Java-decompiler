package com.javalens.ui.theme;

import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.awt.image.BufferedImage;

import static org.assertj.core.api.Assertions.assertThat;

/** The SVG artwork loads and renders at icon sizes; the choice of the drawing and the High Contrast tint behave. */
class BrandingTest {
    @Test
    void theIconRendersAtEverySize() {
        for (int px : Branding.ICON_SIZES) {
            BufferedImage img = Branding.image(px);
            assertThat(img.getWidth()).as("width of %d", px).isEqualTo(px);
            assertThat(img.getHeight()).as("height of %d", px).isEqualTo(px);
            // A lens is drawn, and there is no tile behind it.
            assertThat(coverage(img)).as("coverage of %d", px).isBetween(0.25, 0.75);
            assertThat(img.getRGB(0, 0) >>> 24).as("corner of %d", px).isZero();
            assertThat(img.getRGB(px - 1, 0) >>> 24).as("other corner of %d", px).isZero();
        }
    }

    @Test
    void smallIconsHaveTheirOwnDrawing() {
        assertThat(Branding.drawing(16)).isEqualTo("icon-16");
        assertThat(Branding.drawing(25)).isEqualTo("icon-25");
        assertThat(Branding.drawing(22)).isEqualTo("icon-small");
        assertThat(Branding.drawing(40)).isEqualTo("icon-40");
        assertThat(Branding.drawing(48)).isEqualTo("icon");
        assertThat(Branding.drawing(1024)).isEqualTo("icon");
    }

    /** Across the stem of the J, no pixel is half line and half background. */
    @Test
    void theLinesOfSmallIconsAreOnWholePixels() {
        for (int px : new int[]{16, 20, 24, 25, 28, 30, 32, 35, 36, 40, 42}) {
            int line = 0;
            for (int x = Math.round(px * 0.44f); x < Math.round(px * 0.6f); x++) {
                int a = Branding.image(px).getRGB(x, Math.round(px * 0.38f)) >>> 24;
                assertThat(a).as("column %d at %d px", x, px).satisfiesAnyOf(v -> assertThat(v).isLessThan(10), v -> assertThat(v).isGreaterThan(245));
                line += a > 245 ? 1 : 0;
            }
            assertThat(line).as("width of the stem at %d px", px).isBetween(2, 4);
        }
    }

    @Test
    void windowsFindsEverySizeItAsksFor() {
        assertThat(Branding.windowIcons()).hasSize(Branding.ICON_SIZES.length);
        assertThat(Branding.ICON_SIZES).contains(16, 20, 24, 30, 32, 36, 48, 64, 96, 256);
    }

    @Test
    void tintKeepsTheShapeAndReplacesTheColour() {
        BufferedImage mono = Branding.image(48);
        BufferedImage white = Branding.tinted(48, Color.WHITE);
        for (int y = 0; y < 48; y++) {
            for (int x = 0; x < 48; x++) {
                int a = mono.getRGB(x, y) >>> 24;
                assertThat(white.getRGB(x, y) >>> 24).isEqualTo(a);
                if (a > 0) {
                    assertThat(white.getRGB(x, y) & 0xFFFFFF).isEqualTo(0xFFFFFF);
                }
            }
        }
    }

    private static double coverage(BufferedImage img) {
        long drawn = 0;
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                if ((img.getRGB(x, y) >>> 24) > 32) {
                    drawn++;
                }
            }
        }
        return (double) drawn / ((long) img.getWidth() * img.getHeight());
    }
}
