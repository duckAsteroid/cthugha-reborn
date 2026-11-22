package io.github.duckasteroid.cthugha.display.phase;

/**
 * Opacity over time of a flash shown as a screen overlay: fully opaque for {@code hold} seconds
 * after {@link #restart}, then fading linearly to nothing over {@code fade} seconds. A buffer
 * flash needs no timer, since blur fades it; an overlay is redrawn every frame and needs one.
 * Hold and fade are read at each {@link #opacity} call, so changing them affects a flash already
 * showing.
 */
final class FlashTimer {

    private long startNanos;
    private boolean started;

    /** Starts (or restarts) the flash at {@code nowNanos}. */
    void restart(long nowNanos) {
        startNanos = nowNanos;
        started = true;
    }

    /** Opacity 0–1 at {@code nowNanos}; 0 before the first {@link #restart}. */
    double opacity(long nowNanos, double hold, double fade) {
        if (!started) return 0.0;
        return opacityAt((nowNanos - startNanos) / 1e9, hold, fade);
    }

    /** Opacity {@code elapsed} seconds into a flash. */
    static double opacityAt(double elapsed, double hold, double fade) {
        if (elapsed < 0) return 0.0;
        if (elapsed < hold) return 1.0;
        if (fade <= 0) return 0.0;
        double t = (elapsed - hold) / fade;
        return t >= 1.0 ? 0.0 : 1.0 - t;
    }
}
