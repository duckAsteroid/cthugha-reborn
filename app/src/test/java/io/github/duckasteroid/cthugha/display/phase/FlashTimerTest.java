package io.github.duckasteroid.cthugha.display.phase;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FlashTimerTest {

    private static final long SECOND = 1_000_000_000L;

    @Test
    void holdsThenFadesLinearlyThenDisappears() {
        assertEquals(1.0, FlashTimer.opacityAt(0.0, 0.5, 1.0), 1e-12);
        assertEquals(1.0, FlashTimer.opacityAt(0.49, 0.5, 1.0), 1e-12);
        assertEquals(1.0, FlashTimer.opacityAt(0.5, 0.5, 1.0), 1e-12);
        assertEquals(0.75, FlashTimer.opacityAt(0.75, 0.5, 1.0), 1e-12);
        assertEquals(0.25, FlashTimer.opacityAt(1.25, 0.5, 1.0), 1e-12);
        assertEquals(0.0, FlashTimer.opacityAt(1.5, 0.5, 1.0), 1e-12);
        assertEquals(0.0, FlashTimer.opacityAt(30.0, 0.5, 1.0), 1e-12);
    }

    @Test
    void zeroFadeCutsOffAtTheEndOfTheHold() {
        assertEquals(1.0, FlashTimer.opacityAt(0.99, 1.0, 0.0), 1e-12);
        assertEquals(0.0, FlashTimer.opacityAt(1.0, 1.0, 0.0), 1e-12);
    }

    @Test
    void zeroHoldStartsFadingImmediately() {
        assertEquals(1.0, FlashTimer.opacityAt(0.0, 0.0, 2.0), 1e-12);
        assertEquals(0.5, FlashTimer.opacityAt(1.0, 0.0, 2.0), 1e-12);
    }

    @Test
    void invisibleUntilFirstStarted() {
        FlashTimer timer = new FlashTimer();
        assertEquals(0.0, timer.opacity(5 * SECOND, 0.5, 1.0), 1e-12);
    }

    @Test
    void restartBeginsANewHold() {
        FlashTimer timer = new FlashTimer();
        timer.restart(0);
        assertEquals(0.0, timer.opacity(2 * SECOND, 0.5, 1.0), 1e-12);

        timer.restart(2 * SECOND);
        assertEquals(1.0, timer.opacity(2 * SECOND + SECOND / 4, 0.5, 1.0), 1e-12);
        assertEquals(0.5, timer.opacity(3 * SECOND, 0.5, 1.0), 1e-12);
    }
}
