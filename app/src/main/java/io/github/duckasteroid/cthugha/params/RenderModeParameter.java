package io.github.duckasteroid.cthugha.params;

import io.github.duckasteroid.cthugha.params.values.EnumParameter;

import java.util.Arrays;

/**
 * The {@link RenderMode} choice of one rendered element (a wave, the quote, flash images, the
 * video). Owners ask it which pass to draw in — {@link #inBuffer()} from {@code indexedRender},
 * {@link #onScreen()} from {@code screenRender} — and tie their mode-specific dials to it with
 * {@link #bufferOnly} / {@link #overlayOnly}, which set the remote UI's visible-when hint
 * against this parameter's name. Those dials must be siblings of this parameter in the tree,
 * since visible-when resolves among siblings.
 */
public class RenderModeParameter extends EnumParameter<RenderMode> {

    public RenderModeParameter(String name, RenderMode initial) {
        super(name, Arrays.asList(RenderMode.values()), initial);
    }

    public RenderMode mode() {
        return getEnumeration();
    }

    /** True in BUFFER or BOTH: draw from {@code indexedRender}. */
    public boolean inBuffer() {
        return mode().inBuffer();
    }

    /** True in OVERLAY or BOTH: draw from {@code screenRender}. */
    public boolean onScreen() {
        return mode().onScreen();
    }

    /** Shows {@code node} in the remote UI only while this mode is BUFFER or BOTH. */
    public <N extends ParamNode> N bufferOnly(N node) {
        node.withVisibleWhen(getName(), RenderMode.BUFFER.name(), RenderMode.BOTH.name());
        return node;
    }

    /** Shows {@code node} in the remote UI only while this mode is OVERLAY or BOTH. */
    public <N extends ParamNode> N overlayOnly(N node) {
        node.withVisibleWhen(getName(), RenderMode.OVERLAY.name(), RenderMode.BOTH.name());
        return node;
    }
}
