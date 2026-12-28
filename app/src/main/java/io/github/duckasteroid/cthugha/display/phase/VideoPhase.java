package io.github.duckasteroid.cthugha.display.phase;

import com.asteroid.duck.opengl.util.RenderContext;
import com.asteroid.duck.opengl.util.renderaction.RenderActionQueue;
import com.asteroid.duck.opengl.util.resources.texture.Filter;
import com.asteroid.duck.opengl.util.resources.texture.Texture;
import com.asteroid.duck.opengl.util.resources.texture.Wrap;
import io.github.duckasteroid.cthugha.display.BlendMode;
import io.github.duckasteroid.cthugha.display.ColorMode;
import io.github.duckasteroid.cthugha.display.TextureBakeRenderer;
import io.github.duckasteroid.cthugha.params.ContainerNode;
import io.github.duckasteroid.cthugha.params.IndexRange;
import io.github.duckasteroid.cthugha.params.ParamNode;
import io.github.duckasteroid.cthugha.params.RenderMode;
import io.github.duckasteroid.cthugha.params.RenderModeParameter;
import io.github.duckasteroid.cthugha.params.UiHint;
import io.github.duckasteroid.cthugha.params.transform.TransformParams;
import io.github.duckasteroid.cthugha.params.values.BooleanParameter;
import io.github.duckasteroid.cthugha.params.values.DoubleParameter;
import io.github.duckasteroid.cthugha.params.values.EnumParameter;
import io.github.duckasteroid.cthugha.params.values.IntegerParameter;
import io.github.duckasteroid.cthugha.video.VideoEntry;
import io.github.duckasteroid.cthugha.video.VideoLibrary;
import org.bytedeco.ffmpeg.global.avutil;
import org.bytedeco.javacv.FFmpegFrameGrabber;
import org.bytedeco.javacv.Frame;
import org.bytedeco.javacv.FrameGrabber;
import org.joml.Matrix4f;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.Buffer;
import java.nio.ByteBuffer;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;

import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL15.glBindBuffer;
import static org.lwjgl.opengl.GL15.glDeleteBuffers;
import static org.lwjgl.opengl.GL15.glGenBuffers;
import static org.lwjgl.opengl.GL21.GL_PIXEL_UNPACK_BUFFER;
import static org.lwjgl.opengl.GL30.GL_MAP_WRITE_BIT;
import static org.lwjgl.opengl.GL30.glMapBufferRange;
import static org.lwjgl.opengl.GL32.GL_ALREADY_SIGNALED;
import static org.lwjgl.opengl.GL32.GL_CONDITION_SATISFIED;
import static org.lwjgl.opengl.GL32.GL_SYNC_GPU_COMMANDS_COMPLETE;
import static org.lwjgl.opengl.GL32.glClientWaitSync;
import static org.lwjgl.opengl.GL32.glDeleteSync;
import static org.lwjgl.opengl.GL32.glFenceSync;
import static org.lwjgl.opengl.GL44.GL_MAP_COHERENT_BIT;
import static org.lwjgl.opengl.GL44.GL_MAP_PERSISTENT_BIT;
import static org.lwjgl.opengl.GL44.glBufferStorage;

/**
 * Plays a single video file on loop, drawn according to {@link #mode}: as an alpha-blended
 * overlay on top of the visualisation (OVERLAY, the default), stamped into the indexed buffer on
 * every simulation step (BUFFER) so translate and blur carry it like the rest of the flame, or
 * both. Both paths go through {@link TextureBakeRenderer} with the same placement
 * ({@link #transform}), colour shaping (Color Mode, Invert, Vignette) and {@link BlendMode} at
 * {@link #alpha}; in the buffer the shaped frame's luma maps onto {@link #indexRange} and the
 * blend acts on the palette index.
 *
 * <p>Decoding happens on a background thread, which writes each frame straight into a slot of a
 * persistently mapped pixel-unpack buffer ({@link UploadRing}); the GL thread only issues a
 * GPU-side {@code glTexSubImage2D} from that slot into a texture allocated per video, once per
 * displayed frame in {@link #frameUpdate}, so no pixel data passes through it.</p>
 *
 * <p>Playback rate is paced against each frame's PTS ({@link #speed}), not free-running decode
 * throughput.
 */
public class VideoPhase implements RenderPhase {

    private static final Logger LOG = LoggerFactory.getLogger(VideoPhase.class);

    static {
        // FFmpeg's native av_log writes straight to stderr, bypassing SLF4J/logback entirely —
        // by default it dumps a full container/stream info block on every grabber.start() call,
        // which repeats on every loop restart. This is a process-wide native setting (not
        // per-grabber), so set it once here rather than per-instance. AV_LOG_ERROR still lets
        // genuine decode errors through.
        avutil.av_log_set_level(avutil.AV_LOG_ERROR);
    }

    public final BooleanParameter enabled = new BooleanParameter("Enabled", true);
    public final RenderModeParameter mode = new RenderModeParameter("Mode", RenderMode.OVERLAY);
    public final IndexRange indexRange = new IndexRange();
    public final DoubleParameter alpha = new DoubleParameter("Alpha", 0.0, 1.0, 0.5);
    public final EnumParameter<BlendMode> blendMode =
            new EnumParameter<>("Blend Mode", Arrays.asList(BlendMode.values()));
    public final EnumParameter<ColorMode> colorMode =
            new EnumParameter<>("Color Mode", Arrays.asList(ColorMode.values()));
    public final BooleanParameter invert = new BooleanParameter("Invert", false);
    // 0 disables the vignette entirely (Darkness defaults to 0). Radius is the normalised
    // (screen-diagonal-independent) distance from centre where the darkening fade begins.
    public final DoubleParameter vignetteRadius = new DoubleParameter("Vignette Radius", 0.05, 1.5, 0.75);
    public final DoubleParameter vignetteDarkness = new DoubleParameter("Vignette Darkness", 0.0, 1.0, 0.0);
    // Same translate/scale/shear/rotate(+pivot)/perspective convention as QuotePhase's own
    // `transform` and each wave model's — see TransformParams.applyTo for the exact NDC-space
    // matrix built from these params.
    public final TransformParams transform = new TransformParams("Transform");
    // Playback rate multiplier, read live by the decode thread every frame (same unsynchronised
    // cross-thread read convention as `alpha`/`enabled` above — animatable via the standard
    // "Animate" binding since it's just a normal DoubleParameter leaf). 0 holds on the current
    // frame (pause); values above 1 fast-forward.
    public final DoubleParameter speed = new DoubleParameter("Speed", 0.0, 4.0, 1.0);
    // Independent of `speed` so a binding/trigger can pause/resume without disturbing whatever
    // rate was dialled in — resuming picks the current `speed` back up rather than a fixed value.
    public final BooleanParameter paused = new BooleanParameter("Paused", false);
    public final BooleanParameter loop = new BooleanParameter("Loop", true);
    // -1 plays the whole file; otherwise an index into currentEntry.chapters(), clamping playback
    // to [start, end) — see decodeLoop. A disruptive picker value (same reasoning as the "Video"
    // picker itself), so excluded from animation.
    public final IntegerParameter chapter = new IntegerParameter("Chapter", -1, 255, -1);
    // Live playback position in seconds, published once per decoded frame (see decodeLoop) purely
    // for the remote UI's timeline playhead — see UiHint.POSITION_OF.
    public final DoubleParameter position = new DoubleParameter("Position", 0.0, 1_000_000.0, 0.0);

    private final VideoLibrary videoLibrary;

    // Picked eagerly at construction (not in init()) because CthughaWindow calls
    // registerActions() — via ActionTreeBuilder.build() — BEFORE init(), so registerActions()
    // cannot gate on any GL resource (e.g. `shader`) that init() creates; it needs a signal
    // for "is there a video to play" that already exists at construction time. Also the source
    // of truth VideosLibraryNode reads to sync its picker's initial selection.
    private volatile VideoEntry currentEntry;

    /** Plays videos from {@code videos/} in the working directory. */
    public VideoPhase() {
        this(new VideoLibrary(Paths.get("videos")));
    }

    /** Plays videos from {@code library}. */
    public VideoPhase(VideoLibrary library) {
        this.videoLibrary = library;
        this.currentEntry = library.entries().isEmpty() ? null : library.random();
        // Seed the initial chapter selection from currentEntry's own defaultChapter (if any),
        // mirroring what loadVideo does on every later switch.
        chapter.setValue(resolveDefaultChapterIndex(currentEntry));
    }

    private RenderActionQueue renderActions;

    private TextureBakeRenderer renderer;
    private Texture videoTex;
    // Computed once per displayed frame (frameUpdate) and shared by every stamp that frame, so
    // the transform's spins and animations advance once per frame however many passes draw.
    private final Matrix4f placement = new Matrix4f();
    private float aspect = 1f;

    private FFmpegFrameGrabber grabber;
    private Thread decodeThread;
    private volatile boolean running = false;

    private int videoWidth;
    private int videoHeight;

    // Frames pass from the decode thread to the GL thread through this ring of pixel-unpack
    // buffer slots (see UploadRing). Replaced only while no decode thread is running.
    private volatile UploadRing uploadRing;
    // Set by the decode thread when a frame doesn't fit a slot, so it is only logged once.
    private volatile boolean oversizeLogged;

    @Override
    public void init(RenderContext ctx) throws IOException {
        if (currentEntry == null) {
            LOG.warn("No videos in manifest.json / videos/ dir — VideoPhase disabled");
            return;
        }
        LOG.info("Playing video overlay: {}", currentEntry.file());

        renderer = new TextureBakeRenderer();
        renderer.init(ctx);

        videoTex = new Texture();
        videoTex.setInternalFormat(GL_RGBA);
        videoTex.setImageFormat(GL_RGBA);
        videoTex.setDataType(GL_UNSIGNED_BYTE);
        videoTex.setFilter(Filter.LINEAR);
        videoTex.setWrap(Wrap.CLAMP_TO_EDGE);

        grabber = newGrabber(currentEntry);
        try {
            grabber.start();
        } catch (FrameGrabber.Exception e) {
            throw new IOException("Failed to start video grabber for " + currentEntry.file(), e);
        }
        videoWidth = grabber.getImageWidth();
        videoHeight = grabber.getImageHeight();
        // GPU storage allocated once here on the GL thread; every later frame reuses it via
        // glTexSubImage2D (see frameUpdate), never reallocating.
        videoTex.generate(videoWidth, videoHeight, (ByteBuffer) null);
        uploadRing = new UploadRing(UploadRing.slotSizeFor(videoWidth, videoHeight));

        running = true;
        decodeThread = Thread.ofVirtual()
                .uncaughtExceptionHandler(this::onDecodeThreadDied)
                .start(this::decodeLoop);
    }

    private void onDecodeThreadDied(Thread t, Throwable e) {
        LOG.error("Video decode thread died unexpectedly; video overlay stopped", e);
        running = false;
    }

    private FFmpegFrameGrabber newGrabber(VideoEntry entry) {
        FFmpegFrameGrabber g = new FFmpegFrameGrabber(videoLibrary.pathOf(entry).toFile());
        // Ask FFmpeg's internal swscale to hand back RGBA directly, so the Java side does zero
        // colour-space conversion — matches GL_RGBA/GL_UNSIGNED_BYTE exactly (byte order R,G,B,A).
        g.setPixelFormat(avutil.AV_PIX_FMT_RGBA);
        return g;
    }

    /** The video currently playing (or about to start playing, right after {@link #loadVideo}). */
    public VideoEntry currentEntry() {
        return currentEntry;
    }

    public VideoLibrary videoLibrary() {
        return videoLibrary;
    }

    /**
     * Switches playback to {@code entry} live. Callable from any thread (mirrors
     * {@code FlashPhase.requestFlash}) — the blocking teardown of the old decode thread/grabber
     * happens here, off the GL thread, so switching videos never stalls the render loop; only
     * the (fast) texture reallocation is marshalled onto the GL thread via {@link #renderActions}.
     */
    public void loadVideo(VideoEntry entry) {
        if (entry == null || entry.equals(currentEntry)) return;

        stopPlayback();
        boolean oldDecodeStopped = decodeThread == null || !decodeThread.isAlive();

        FFmpegFrameGrabber newGrabber = newGrabber(entry);
        try {
            newGrabber.start();
        } catch (FrameGrabber.Exception e) {
            LOG.error("Failed to start video grabber for {}", entry.file(), e);
            return;
        }
        int newWidth = newGrabber.getImageWidth();
        int newHeight = newGrabber.getImageHeight();
        grabber = newGrabber;
        currentEntry = entry;
        // Chapter indices are only meaningful against the video they were selected for — jump to
        // the new video's own named defaultChapter (if it has one), else "Whole Video", rather
        // than silently keeping a now-mismatched index (or one that happens to coincide with an
        // unrelated chapter).
        chapter.setValue(resolveDefaultChapterIndex(entry));
        LOG.info("Loading video overlay: {}", entry.file());

        renderActions.enqueue("loadVideo", ctx -> {
            if (newWidth != videoWidth || newHeight != videoHeight) {
                videoWidth = newWidth;
                videoHeight = newHeight;
                videoTex.generate(videoWidth, videoHeight, (ByteBuffer) null);
            }
            // A fresh ring drops any frame the old decode thread published but the GL thread
            // hadn't taken: it is strided for the old video, and uploading it against the new
            // dimensions could read past the slot, which crashes the GL driver rather than Java.
            // The old ring is only freed once its decode thread has stopped writing to it.
            UploadRing old = uploadRing;
            if (oldDecodeStopped) {
                if (old != null) old.dispose();
            } else {
                LOG.warn("Previous video decode thread still running; leaking its upload buffer");
            }
            uploadRing = new UploadRing(UploadRing.slotSizeFor(videoWidth, videoHeight));
            oversizeLogged = false;

            running = true;
            decodeThread = Thread.ofVirtual()
                    .uncaughtExceptionHandler(this::onDecodeThreadDied)
                    .start(this::decodeLoop);
        });
    }

    /**
     * Runs entirely on decodeThread; only this thread ever calls grabber.grab*()/restart().
     * Paces itself against each frame's PTS (scaled by {@link #speed}) rather than decoding
     * flat-out, so playback runs at real speed by default and can be slowed/sped/paused live.
     */
    private void decodeLoop() {
        long lastPtsUs = -1;
        int lastChapterIndex = Integer.MIN_VALUE;
        try {
            while (running) {
                double currentSpeed = speed.value;
                if (paused.value || currentSpeed <= 0.0) {
                    // Paused — hold the last displayed frame; don't advance or burn CPU.
                    if (!sleepMillis(50)) return;
                    continue;
                }

                int chapterIndex = chapter.value;
                VideoEntry.Chapter active = resolveChapter(chapterIndex);
                if (chapterIndex != lastChapterIndex) {
                    // Chapter selection changed since the last iteration (including switching
                    // back to "Whole Video") — jump to the new range's start before grabbing.
                    seekTo(active != null ? active.start() : 0.0);
                    lastChapterIndex = chapterIndex;
                    lastPtsUs = -1;
                    continue;
                }

                Frame frame;
                try {
                    frame = grabber.grabImage();
                } catch (FrameGrabber.Exception e) {
                    LOG.warn("Error decoding video frame; restarting stream", e);
                    safeRestart();
                    lastPtsUs = -1;
                    continue;
                }

                // End of stream, or (with a chapter selected) end of that chapter's range —
                // handled identically: wrap to the range's start if looping, else hold.
                boolean rangeEnded = frame == null
                        || (active != null && frame.timestamp >= (long) (active.end() * 1_000_000));
                if (rangeEnded) {
                    double restartAt = active != null ? active.start() : 0.0;
                    if (loop.value) {
                        seekTo(restartAt);
                        lastPtsUs = -1;
                        continue;
                    }
                    // Hold the last displayed frame until looping is turned back on.
                    while (running && !loop.value) {
                        if (!sleepMillis(100)) return;
                    }
                    if (running) {
                        seekTo(restartAt);
                        lastPtsUs = -1;
                    }
                    continue;
                }
                if (frame.image == null) continue;

                // Pace this frame's display against wall-clock time, scaled by the current speed,
                // rather than showing it as soon as it's decoded — otherwise playback runs at
                // whatever rate the decoder happens to keep up with, not the video's own rate.
                long ptsUs = frame.timestamp;
                if (lastPtsUs >= 0) {
                    long deltaUs = ptsUs - lastPtsUs;
                    if (deltaUs > 0) {
                        long sleepUs = (long) (deltaUs / currentSpeed);
                        if (sleepUs > 0 && !sleepMillis(sleepUs / 1000, (int) (sleepUs % 1000) * 1000)) {
                            return;
                        }
                    }
                }
                lastPtsUs = ptsUs;
                position.setValue(ptsUs / 1_000_000.0);

                ByteBuffer src = (ByteBuffer) frame.image[0];
                // The Buffer object is reused by the grabber across calls, so its position/limit
                // may be wherever the previous consumer (us) left them — always reset to the
                // full extent before reading, rather than trusting incoming position/limit.
                ((Buffer) src).clear();
                if (!uploadRing.write(src, frame.imageStride) && !oversizeLogged) {
                    oversizeLogged = true;
                    LOG.warn("Video frame of {} bytes doesn't fit an upload slot; frames dropped", src.remaining());
                }
            }
        } catch (Throwable t) {
            LOG.error("Video decode loop terminated unexpectedly", t);
        }
    }

    private boolean sleepMillis(long millis) {
        return sleepMillis(millis, 0);
    }

    /** @return false if interrupted (caller should stop), true if the sleep completed normally. */
    private boolean sleepMillis(long millis, int nanos) {
        try {
            Thread.sleep(millis, nanos);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private void safeRestart() {
        try {
            grabber.restart();
        } catch (FrameGrabber.Exception e) {
            LOG.error("Failed to restart video grabber; stopping decode thread", e);
            running = false;
        }
    }

    /** The chapter at {@code index} in the currently-playing video, or {@code null} if unselected/out of range. */
    private VideoEntry.Chapter resolveChapter(int index) {
        VideoEntry entry = currentEntry;
        if (index < 0 || entry == null) return null;
        List<VideoEntry.Chapter> chapters = entry.chapters();
        return index < chapters.size() ? chapters.get(index) : null;
    }

    /**
     * Index of {@code entry}'s named {@code defaultChapter} within its own chapter list, or -1
     * (whole video) if the entry has none, or names one that doesn't match any chapter.
     */
    private static int resolveDefaultChapterIndex(VideoEntry entry) {
        if (entry == null || entry.defaultChapter() == null) return -1;
        List<VideoEntry.Chapter> chapters = entry.chapters();
        for (int i = 0; i < chapters.size(); i++) {
            if (chapters.get(i).name().equals(entry.defaultChapter())) return i;
        }
        return -1;
    }

    /** Seeks the grabber to {@code seconds}; falls back to a full restart if the seek itself fails. */
    private void seekTo(double seconds) {
        try {
            grabber.setTimestamp((long) (seconds * 1_000_000));
        } catch (FrameGrabber.Exception e) {
            LOG.warn("Failed to seek video grabber; restarting stream instead", e);
            safeRestart();
        }
    }

    /**
     * Uploads the newest decoded frame, if one is ready, and computes this frame's placement.
     * With no new frame the last upload is reused — which is also how playback naturally
     * throttles to whatever the decoder can sustain.
     */
    @Override
    public void frameUpdate(RenderContext ctx) {
        if (renderer == null || !enabled.value) return;
        renderer.setTexture(videoTex); // binds videoTex on the active unit for the upload
        uploadRing.uploadNewest(videoWidth, videoHeight);
        aspect = PhaseConfig.aspect(ctx);
        transform.applyTo(placement.identity(), aspect);
    }

    /** Stamps the current frame into the indexed buffer, every simulation step, in BUFFER/BOTH. */
    @Override
    public void indexedRender(RenderContext ctx) {
        if (renderer == null || !enabled.value || !mode.inBuffer()) return;
        stamp(ctx, TextureBakeRenderer.Output.INDEX);
    }

    /** Draws the current frame as a screen overlay in OVERLAY/BOTH. */
    @Override
    public void screenRender(RenderContext ctx) {
        if (renderer == null || !enabled.value || !mode.onScreen()) return;
        stamp(ctx, TextureBakeRenderer.Output.RGBA);
    }

    private void stamp(RenderContext ctx, TextureBakeRenderer.Output output) {
        renderer.setTexture(videoTex);
        renderer.setOutput(output)
                .setTransform(placement)
                // Decoded frames are top-down (row 0 = top scanline); the quad's UVs are bottom-up.
                .setFlipY(true)
                .setIndexRange(indexRange.low.value, indexRange.high.value)
                .setColorShaping(colorMode.getEnumeration(), invert.value, aspect,
                        vignetteRadius.value, vignetteDarkness.value)
                .setBlend(blendMode.getEnumeration(), alpha.value)
                .doRender(ctx);
    }

    @Override
    public void registerActions(ParamNode generalGroup, RenderActionQueue renderActions) {
        this.renderActions = renderActions;
        if (currentEntry == null) return;
        // Named "Playback", not "Video" — the picker's EnumParameter is already named "Video"
        // (VideosLibraryNode) and ParamNode's children list allows duplicate names, which broke
        // path resolution (Videos/Video/... always found the picker, never this group).
        ContainerNode videoGroup = new ContainerNode("Playback");
        videoGroup.withDescription("A video playing on loop for the whole session, drawn as an overlay, "
                + "stamped into the flame, or both.");
        videoGroup.withUiHint(UiHint.DEFAULT_OPEN, "true");
        // Mirrors the "Video" picker's current thumbnail (see VideosLibraryNode) so the
        // currently-loaded video is visible from this panel too, without switching tabs.
        videoGroup.withUiHint(UiHint.PREVIEW_OF, "Video");
        // Rendered as a play/pause overlay on the preview thumbnail instead of its own row —
        // see UiHint.PAUSE_CONTROL. `paused` stays a normal, addressable, serialized leaf.
        videoGroup.withUiHint(UiHint.PAUSE_CONTROL, "Paused");
        paused.withUiHint(UiHint.HIDDEN, "true");
        // Chapter timeline — see UiHint.CHAPTER_CONTROL/POSITION_OF. Both children stay normal,
        // addressable/serialized leaves (HIDDEN only suppresses their own generic row) so the
        // remote UI's timeline can read/PATCH them directly.
        videoGroup.withUiHint(UiHint.CHAPTER_CONTROL, "Chapter");
        videoGroup.withUiHint(UiHint.POSITION_OF, "Position");
        chapter.withUiHint(UiHint.HIDDEN, "true");
        chapter.withNoAnimate();
        position.withUiHint(UiHint.HIDDEN, "true");
        enabled.withDescription("Plays the video; off hides it and stops decoding.");
        alpha.withDescription("Opacity of the video, 0 (invisible) to 1 (fully opaque).");
        blendMode.withDescription("How the video combines with what is under it: Normal, Add, "
                + "Multiply, Screen, Darken or Lighten.");
        colorMode.withDescription("Shows the video in colour, grayscale or pure black and white.");
        invert.withDescription("Inverts the video's colours.");
        vignetteRadius.withDescription("Distance from the centre where the vignette's darkening begins.");
        vignetteDarkness.withDescription("How dark the vignette makes the edges; 0 switches it off.");
        speed.withDescription("Playback rate: 1 is normal speed, 0 holds the current frame, above 1 fast-forwards.");
        paused.withDescription("Pauses playback without changing Speed; resuming carries on at Speed.");
        loop.withDescription("Starts the video (or chapter) again when it reaches the end.");
        chapter.withDescription("Chapter to play, as an index into the video's chapters; -1 plays the whole file.");
        position.withDescription("Current playback position in seconds (read-only; published by the decoder).");
        mode.withDescription("How the video is drawn: as an overlay on top of the visualisation, "
                + "stamped into the indexed render buffer on every step (so translate and blur "
                + "carry it like the rest of the flame), or both. Blend Mode, Alpha, Color Mode, "
                + "Invert and Vignette apply in both places.");
        videoGroup.addChild(enabled);
        videoGroup.addChild(mode);
        indexRange.addTo(videoGroup, mode);
        videoGroup.addChild(alpha);
        videoGroup.addChild(blendMode);
        videoGroup.addChild(colorMode);
        videoGroup.addChild(invert);
        videoGroup.addChild(vignetteRadius);
        videoGroup.addChild(vignetteDarkness);
        videoGroup.addChild(transform);
        videoGroup.addChild(speed);
        videoGroup.addChild(paused);
        videoGroup.addChild(loop);
        videoGroup.addChild(chapter);
        videoGroup.addChild(position);
        // Inserted first so playback controls render above the picker grid.
        generalGroup.addChildFirst(videoGroup);
    }

    /** Stops the current decode thread and grabber, if any. Safe to call off the GL thread. */
    private void stopPlayback() {
        running = false;
        if (decodeThread != null) {
            decodeThread.interrupt();
            try {
                decodeThread.join(2000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        if (grabber != null) {
            try {
                grabber.stop();
                grabber.release();
            } catch (FrameGrabber.Exception e) {
                LOG.warn("Error closing video grabber", e);
            }
        }
    }

    @Override
    public void dispose() {
        stopPlayback();
        if (renderer != null) renderer.dispose();
        if (videoTex != null) videoTex.dispose();
        if (uploadRing != null) uploadRing.dispose();
    }

    /**
     * Pixel-unpack buffer of {@link #SLOTS} frame slots, created with {@code glBufferStorage}
     * and mapped persistent + coherent (as render-core's {@code PboAudioSink} does), so the
     * decode thread writes decoded pixels straight into GPU-visible memory and the GL thread's
     * {@code glTexSubImage2D} is a GPU-side copy from a buffer offset: no pixel data passes
     * through the GL thread. Each upload is fenced; its slot is written again only once the
     * fence has signalled. Create and dispose on the GL thread.
     */
    static final class UploadRing {
        static final int SLOTS = 3;

        private final int slotSize;
        private final int buffer;
        private final ByteBuffer mapped;
        private final FrameSlots slots = new FrameSlots(SLOTS);
        /** Row stride in bytes of the frame in each slot; written before the slot is published. */
        private final int[] strides = new int[SLOTS];
        /** Fence after each in-flight slot's upload. GL thread only. */
        private final long[] fences = new long[SLOTS];

        /**
         * Bytes needed for one RGBA frame. javacv's grabber pads each row to a multiple of
         * 64 pixels at most, so this fits any stride it hands back.
         */
        static int slotSizeFor(int width, int height) {
            return ((width + 63) & ~63) * 4 * height;
        }

        UploadRing(int slotSize) {
            this.slotSize = slotSize;
            long size = (long) slotSize * SLOTS;
            int flags = GL_MAP_WRITE_BIT | GL_MAP_PERSISTENT_BIT | GL_MAP_COHERENT_BIT;
            buffer = glGenBuffers();
            glBindBuffer(GL_PIXEL_UNPACK_BUFFER, buffer);
            glBufferStorage(GL_PIXEL_UNPACK_BUFFER, size, flags);
            mapped = glMapBufferRange(GL_PIXEL_UNPACK_BUFFER, 0, size, flags);
            glBindBuffer(GL_PIXEL_UNPACK_BUFFER, 0);
        }

        /**
         * Decode thread: copies a frame into a free slot and publishes it.
         *
         * @return false if the frame is larger than a slot (dropped); a frame dropped because
         *         every slot is busy still returns true
         */
        boolean write(ByteBuffer frame, int stride) {
            if (frame.remaining() > slotSize) return false;
            int slot = slots.acquire();
            if (slot == FrameSlots.NONE) return true;
            mapped.slice(slot * slotSize, frame.remaining()).put(frame);
            strides[slot] = stride;
            slots.publish(slot);
            return true;
        }

        /**
         * GL thread: frees slots whose uploads have completed, then uploads the newest
         * published frame, if any, into the texture bound to the active unit.
         */
        void uploadNewest(int width, int height) {
            for (int slot = slots.oldestInFlight(); slot != FrameSlots.NONE; slot = slots.oldestInFlight()) {
                int state = glClientWaitSync(fences[slot], 0, 0);
                if (state != GL_ALREADY_SIGNALED && state != GL_CONDITION_SATISFIED) break;
                glDeleteSync(fences[slot]);
                slots.release(slot);
            }
            int slot = slots.takePending();
            if (slot == FrameSlots.NONE) return;
            glBindBuffer(GL_PIXEL_UNPACK_BUFFER, buffer);
            // Row length may exceed the frame width in pixels (swscale alignment padding);
            // tell GL the true row stride so it doesn't read the padding bytes as pixel data.
            glPixelStorei(GL_UNPACK_ROW_LENGTH, strides[slot] / 4);
            glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, width, height, GL_RGBA, GL_UNSIGNED_BYTE,
                    (long) slot * slotSize);
            glPixelStorei(GL_UNPACK_ROW_LENGTH, 0);
            glBindBuffer(GL_PIXEL_UNPACK_BUFFER, 0);
            fences[slot] = glFenceSync(GL_SYNC_GPU_COMMANDS_COMPLETE, 0);
        }

        /** GL thread: deletes the fences and the buffer, which also unmaps it. */
        void dispose() {
            for (int slot = slots.oldestInFlight(); slot != FrameSlots.NONE; slot = slots.oldestInFlight()) {
                glDeleteSync(fences[slot]);
                slots.release(slot);
            }
            glDeleteBuffers(buffer);
        }
    }
}
