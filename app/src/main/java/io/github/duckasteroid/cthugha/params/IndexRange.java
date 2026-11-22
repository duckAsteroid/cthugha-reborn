package io.github.duckasteroid.cthugha.params;

import io.github.duckasteroid.cthugha.params.values.DoubleParameter;

/**
 * The {@code Index Low} / {@code Index High} pair of an element that stamps a texture into the
 * indexed buffer: the stamp's luma 0–1 maps linearly onto palette entries {@code low..high},
 * both as fractions of the palette (0 = first entry, 1 = last). The default full range keeps
 * luma as the index. {@code low > high} is allowed and reverses the mapping.
 */
public final class IndexRange {

    public final DoubleParameter low = new DoubleParameter("Index Low", 0.0, 1.0, 0.0);
    public final DoubleParameter high = new DoubleParameter("Index High", 0.0, 1.0, 1.0);

    public IndexRange() {
        low.withDescription("Palette entry (as a fraction of the palette) that black maps to when "
                + "stamped into the buffer.");
        high.withDescription("Palette entry (as a fraction of the palette) that white maps to when "
                + "stamped into the buffer.");
    }

    /** Adds both dials to {@code parent}, shown only while {@code mode} draws into the buffer. */
    public void addTo(ParamNode parent, RenderModeParameter mode) {
        parent.addChild(mode.bufferOnly(low));
        parent.addChild(mode.bufferOnly(high));
    }

    /** The normalised index a stamp of luma {@code luma} writes (the bake shader's formula). */
    public static double remap(double low, double high, double luma) {
        return low + (high - low) * luma;
    }
}
