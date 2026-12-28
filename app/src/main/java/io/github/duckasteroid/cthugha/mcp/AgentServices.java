package io.github.duckasteroid.cthugha.mcp;

import java.awt.image.BufferedImage;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * What the MCP observation tools need from the running window: the audio analysis and frame
 * captures. Implemented by {@code CthughaWindow}; tests supply a stub.
 */
public interface AgentServices {

    /** One captured frame: the downscaled image, its time on the event log's clock, and the audio state from that frame. */
    record Capture(BufferedImage image, double t, Map<String, Object> audio) {}

    /** The current audio analysis (see {@link AudioState}). */
    Map<String, Object> audioState();

    /**
     * Captures the next displayed frame scaled so its long edge is {@code longEdge} pixels. The
     * future completes once the pixels have been read back, which takes a frame or two; it fails
     * if the window closes first.
     */
    CompletableFuture<Capture> capture(int longEdge);
}
