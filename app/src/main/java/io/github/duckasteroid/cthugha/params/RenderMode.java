package io.github.duckasteroid.cthugha.params;

/**
 * Where a render-phase element (a wave, quote text, a flash image, the video) draws itself: as a
 * screen-space overlay on the final RGBA framebuffer (crisp, immune to blur/translate), baked
 * into the palette-indexed render buffer (subject to blur/translate like the rest of the
 * visualisation), or both at once. See {@link RenderModeParameter}.
 */
public enum RenderMode {
    OVERLAY, BUFFER, BOTH;

    /** True when the element draws into the indexed buffer ({@code indexedRender}): BUFFER or BOTH. */
    public boolean inBuffer() {
        return this != OVERLAY;
    }

    /** True when the element draws as a screen overlay ({@code screenRender}): OVERLAY or BOTH. */
    public boolean onScreen() {
        return this != BUFFER;
    }
}
