package io.github.duckasteroid.cthugha.display;

import io.github.duckasteroid.cthugha.mcp.AgentServices.Capture;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.Dimension;
import java.awt.image.BufferedImage;
import java.nio.ByteBuffer;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executor;
import java.util.function.DoubleSupplier;
import java.util.function.Supplier;

import static org.lwjgl.opengl.GL11.GL_LINEAR;
import static org.lwjgl.opengl.GL11.GL_NEAREST;
import static org.lwjgl.opengl.GL11.GL_RGBA;
import static org.lwjgl.opengl.GL11.GL_RGBA8;
import static org.lwjgl.opengl.GL11.GL_UNSIGNED_BYTE;
import static org.lwjgl.opengl.GL11.glGetInteger;
import static org.lwjgl.opengl.GL11.glReadPixels;
import static org.lwjgl.opengl.GL13.GL_SAMPLES;
import static org.lwjgl.opengl.GL15.GL_READ_ONLY;
import static org.lwjgl.opengl.GL15.GL_STREAM_READ;
import static org.lwjgl.opengl.GL15.glBindBuffer;
import static org.lwjgl.opengl.GL15.glBufferData;
import static org.lwjgl.opengl.GL15.glDeleteBuffers;
import static org.lwjgl.opengl.GL15.glGenBuffers;
import static org.lwjgl.opengl.GL15.glMapBuffer;
import static org.lwjgl.opengl.GL15.glUnmapBuffer;
import static org.lwjgl.opengl.GL21.GL_PIXEL_PACK_BUFFER;
import static org.lwjgl.opengl.GL30.GL_COLOR_ATTACHMENT0;
import static org.lwjgl.opengl.GL30.GL_COLOR_BUFFER_BIT;
import static org.lwjgl.opengl.GL30.GL_DRAW_FRAMEBUFFER;
import static org.lwjgl.opengl.GL30.GL_DRAW_FRAMEBUFFER_BINDING;
import static org.lwjgl.opengl.GL30.GL_FRAMEBUFFER;
import static org.lwjgl.opengl.GL30.GL_READ_FRAMEBUFFER;
import static org.lwjgl.opengl.GL30.GL_READ_FRAMEBUFFER_BINDING;
import static org.lwjgl.opengl.GL30.GL_RENDERBUFFER;
import static org.lwjgl.opengl.GL30.glBindFramebuffer;
import static org.lwjgl.opengl.GL30.glBindRenderbuffer;
import static org.lwjgl.opengl.GL30.glBlitFramebuffer;
import static org.lwjgl.opengl.GL30.glDeleteFramebuffers;
import static org.lwjgl.opengl.GL30.glDeleteRenderbuffers;
import static org.lwjgl.opengl.GL30.glFramebufferRenderbuffer;
import static org.lwjgl.opengl.GL30.glGenFramebuffers;
import static org.lwjgl.opengl.GL30.glGenRenderbuffers;
import static org.lwjgl.opengl.GL30.glRenderbufferStorage;
import static org.lwjgl.opengl.GL32.GL_ALREADY_SIGNALED;
import static org.lwjgl.opengl.GL32.GL_CONDITION_SATISFIED;
import static org.lwjgl.opengl.GL32.GL_SYNC_GPU_COMMANDS_COMPLETE;
import static org.lwjgl.opengl.GL32.glClientWaitSync;
import static org.lwjgl.opengl.GL32.glDeleteSync;
import static org.lwjgl.opengl.GL32.glFenceSync;

/**
 * Captures the displayed frame for the MCP {@code screenshot} tool without making the GL thread
 * wait. {@link #request} may be called from any thread; {@link #frame} runs on the GL thread at
 * the end of each frame's screen pass, while the default framebuffer holds the finished frame.
 *
 * <p>A capture takes two or more frames. On the first, the frame is blitted (scaled, linear) into
 * a small framebuffer the size of the capture, {@code glReadPixels} starts reading it into a
 * pixel-pack buffer and a fence is placed after it. On each later frame the fence is checked
 * with a zero timeout; once it has signalled, the buffer is mapped, its bytes copied out and
 * unmapped. Turning the bytes into an image (flipping them upright) and completing the request
 * happen on another thread. One capture is in flight at a time; later requests wait their turn.
 * A multisampled default framebuffer is first resolved into a full-size framebuffer, since a
 * scaling blit can't read multisampled pixels.</p>
 */
public final class FrameGrabber {

    private static final Logger LOG = LoggerFactory.getLogger(FrameGrabber.class);

    private record Request(int longEdge, CompletableFuture<Capture> future) {}

    /** A capture whose pixels are on their way into {@link #pbo}. */
    private record InFlight(Request request, int width, int height, long fence, double t,
                            Map<String, Object> audio) {}

    private final Queue<Request> requests = new ConcurrentLinkedQueue<>();
    private final DoubleSupplier clock;
    private final Supplier<Map<String, Object>> audio;
    private final Executor encoder;

    private InFlight inFlight;
    private int fbo;
    private int colour;
    private int fboWidth;
    private int fboHeight;
    private int resolveFbo;
    private int resolveColour;
    private int resolveWidth;
    private int resolveHeight;
    private int pbo;
    private int pboSize;
    private Boolean multisampled;
    private volatile boolean disposed;

    /**
     * @param clock   the capture time source (the event log's clock)
     * @param audio   the audio state to pair with each capture, read on the frame it is taken
     * @param encoder runs the conversion to an image and completes the request, off the GL thread
     */
    public FrameGrabber(DoubleSupplier clock, Supplier<Map<String, Object>> audio, Executor encoder) {
        this.clock = clock;
        this.audio = audio;
        this.encoder = encoder;
    }

    /** Asks for the next displayed frame with its long edge {@code longEdge} pixels (at most the window's). */
    public CompletableFuture<Capture> request(int longEdge) {
        CompletableFuture<Capture> future = new CompletableFuture<>();
        if (disposed) {
            future.completeExceptionally(new IllegalStateException("window closed"));
        } else {
            requests.add(new Request(longEdge, future));
        }
        return future;
    }

    /** The capture size: the window's shape with its long edge {@code longEdge}, never larger than the window. */
    static Dimension targetSize(int windowWidth, int windowHeight, int longEdge) {
        int windowLong = Math.max(windowWidth, windowHeight);
        double scale = Math.min(1.0, (double) longEdge / windowLong);
        int w = Math.max(1, (int) Math.round(windowWidth * scale));
        int h = Math.max(1, (int) Math.round(windowHeight * scale));
        return new Dimension(w, h);
    }

    /** GL thread, after the screen pass: finishes a capture whose fence has signalled, or starts the next one. */
    public void frame(int windowWidth, int windowHeight) {
        if (inFlight != null) {
            int status = glClientWaitSync(inFlight.fence(), 0, 0L);
            if (status != GL_ALREADY_SIGNALED && status != GL_CONDITION_SATISFIED) return;
            finish(inFlight);
            inFlight = null;
        }
        Request next = requests.poll();
        while (next != null && next.future().isDone()) next = requests.poll(); // e.g. timed out
        if (next == null || windowWidth <= 0 || windowHeight <= 0) {
            if (next != null) requests.add(next);
            return;
        }
        start(next, windowWidth, windowHeight);
    }

    private void start(Request request, int windowWidth, int windowHeight) {
        Dimension size = targetSize(windowWidth, windowHeight, request.longEdge());
        int prevDraw = glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING);
        int prevRead = glGetInteger(GL_READ_FRAMEBUFFER_BINDING);
        try {
            if (multisampled == null) {
                glBindFramebuffer(GL_READ_FRAMEBUFFER, 0);
                multisampled = glGetInteger(GL_SAMPLES) > 0;
            }
            ensureFbo(size.width, size.height);
            int source = 0;
            if (multisampled) {
                ensureResolveFbo(windowWidth, windowHeight);
                glBindFramebuffer(GL_READ_FRAMEBUFFER, 0);
                glBindFramebuffer(GL_DRAW_FRAMEBUFFER, resolveFbo);
                glBlitFramebuffer(0, 0, windowWidth, windowHeight, 0, 0, windowWidth, windowHeight,
                        GL_COLOR_BUFFER_BIT, GL_NEAREST);
                source = resolveFbo;
            }
            glBindFramebuffer(GL_READ_FRAMEBUFFER, source);
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER, fbo);
            glBlitFramebuffer(0, 0, windowWidth, windowHeight, 0, 0, size.width, size.height,
                    GL_COLOR_BUFFER_BIT, GL_LINEAR);

            int bytes = size.width * size.height * 4;
            if (pbo == 0) pbo = glGenBuffers();
            glBindBuffer(GL_PIXEL_PACK_BUFFER, pbo);
            if (bytes != pboSize) {
                glBufferData(GL_PIXEL_PACK_BUFFER, bytes, GL_STREAM_READ);
                pboSize = bytes;
            }
            glBindFramebuffer(GL_READ_FRAMEBUFFER, fbo);
            glReadPixels(0, 0, size.width, size.height, GL_RGBA, GL_UNSIGNED_BYTE, 0L);
            long fence = glFenceSync(GL_SYNC_GPU_COMMANDS_COMPLETE, 0);
            inFlight = new InFlight(request, size.width, size.height, fence, clock.getAsDouble(), audio.get());
        } catch (RuntimeException e) {
            LOG.warn("Frame capture failed", e);
            request.future().completeExceptionally(e);
        } finally {
            glBindBuffer(GL_PIXEL_PACK_BUFFER, 0);
            glBindFramebuffer(GL_READ_FRAMEBUFFER, prevRead);
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER, prevDraw);
        }
    }

    private void finish(InFlight capture) {
        glDeleteSync(capture.fence());
        glBindBuffer(GL_PIXEL_PACK_BUFFER, pbo);
        ByteBuffer mapped = glMapBuffer(GL_PIXEL_PACK_BUFFER, GL_READ_ONLY);
        byte[] pixels = null;
        if (mapped != null) {
            pixels = new byte[capture.width() * capture.height() * 4];
            mapped.get(0, pixels);
            glUnmapBuffer(GL_PIXEL_PACK_BUFFER);
        }
        glBindBuffer(GL_PIXEL_PACK_BUFFER, 0);
        if (pixels == null) {
            capture.request().future().completeExceptionally(new IllegalStateException("could not map capture buffer"));
            return;
        }
        byte[] data = pixels;
        encoder.execute(() -> capture.request().future().complete(new Capture(
                toImage(data, capture.width(), capture.height()), capture.t(), capture.audio())));
    }

    /** RGBA rows, bottom row first (as GL reads them), to an upright RGB image. */
    static BufferedImage toImage(byte[] rgba, int width, int height) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        int[] row = new int[width];
        for (int y = 0; y < height; y++) {
            int src = (height - 1 - y) * width * 4;
            for (int x = 0; x < width; x++) {
                int i = src + x * 4;
                row[x] = (rgba[i] & 0xFF) << 16 | (rgba[i + 1] & 0xFF) << 8 | (rgba[i + 2] & 0xFF);
            }
            image.setRGB(0, y, width, 1, row, 0, width);
        }
        return image;
    }

    private void ensureFbo(int width, int height) {
        if (fbo != 0 && width == fboWidth && height == fboHeight) return;
        if (fbo == 0) {
            fbo = glGenFramebuffers();
            colour = glGenRenderbuffers();
        }
        glBindRenderbuffer(GL_RENDERBUFFER, colour);
        glRenderbufferStorage(GL_RENDERBUFFER, GL_RGBA8, width, height);
        glBindRenderbuffer(GL_RENDERBUFFER, 0);
        glBindFramebuffer(GL_FRAMEBUFFER, fbo);
        glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_RENDERBUFFER, colour);
        fboWidth = width;
        fboHeight = height;
    }

    private void ensureResolveFbo(int width, int height) {
        if (resolveFbo != 0 && width == resolveWidth && height == resolveHeight) return;
        if (resolveFbo == 0) {
            resolveFbo = glGenFramebuffers();
            resolveColour = glGenRenderbuffers();
        }
        glBindRenderbuffer(GL_RENDERBUFFER, resolveColour);
        glRenderbufferStorage(GL_RENDERBUFFER, GL_RGBA8, width, height);
        glBindRenderbuffer(GL_RENDERBUFFER, 0);
        glBindFramebuffer(GL_FRAMEBUFFER, resolveFbo);
        glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_RENDERBUFFER, resolveColour);
        resolveWidth = width;
        resolveHeight = height;
    }

    /** GL thread: frees the GL objects and fails any capture still waiting. */
    public void dispose() {
        disposed = true;
        IllegalStateException closed = new IllegalStateException("window closed");
        if (inFlight != null) {
            glDeleteSync(inFlight.fence());
            inFlight.request().future().completeExceptionally(closed);
            inFlight = null;
        }
        for (Request r; (r = requests.poll()) != null; ) r.future().completeExceptionally(closed);
        if (pbo != 0) glDeleteBuffers(pbo);
        if (fbo != 0) glDeleteFramebuffers(fbo);
        if (colour != 0) glDeleteRenderbuffers(colour);
        if (resolveFbo != 0) glDeleteFramebuffers(resolveFbo);
        if (resolveColour != 0) glDeleteRenderbuffers(resolveColour);
    }
}
