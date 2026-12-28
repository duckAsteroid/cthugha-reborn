package io.github.duckasteroid.cthugha.display;

import org.junit.jupiter.api.Test;

import java.awt.Dimension;
import java.awt.image.BufferedImage;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The GL-free parts of {@link FrameGrabber}: sizing and turning read-back pixels into an image. */
class FrameGrabberTest {

    @Test
    void scalesTheLongEdgeKeepingTheShape() {
        assertEquals(new Dimension(512, 288), FrameGrabber.targetSize(1920, 1080, 512));
        assertEquals(new Dimension(288, 512), FrameGrabber.targetSize(1080, 1920, 512));
    }

    @Test
    void neverScalesUp() {
        assertEquals(new Dimension(640, 360), FrameGrabber.targetSize(640, 360, 1024));
    }

    @Test
    void flipsRowsUpright() {
        // 1×2 RGBA, bottom row first as glReadPixels returns it: bottom red, top blue.
        byte[] rgba = {(byte) 255, 0, 0, (byte) 255, 0, 0, (byte) 255, (byte) 255};
        BufferedImage image = FrameGrabber.toImage(rgba, 1, 2);
        assertEquals(0x0000FF, image.getRGB(0, 0) & 0xFFFFFF, "top row is the last one read");
        assertEquals(0xFF0000, image.getRGB(0, 1) & 0xFFFFFF);
    }
}
