package io.github.duckasteroid.cthugha.display.phase;

import com.asteroid.duck.opengl.util.RenderContext;
import com.asteroid.duck.opengl.util.renderaction.RenderActionQueue;
import com.asteroid.duck.opengl.util.resources.texture.Filter;
import com.asteroid.duck.opengl.util.resources.texture.Texture;
import io.github.duckasteroid.cthugha.display.BlendMode;
import io.github.duckasteroid.cthugha.display.TextureBakeRenderer;
import io.github.duckasteroid.cthugha.img.RandomImageSource;
import io.github.duckasteroid.cthugha.params.IndexRange;
import io.github.duckasteroid.cthugha.params.ParamNode;
import io.github.duckasteroid.cthugha.params.RenderMode;
import io.github.duckasteroid.cthugha.params.RenderModeParameter;
import io.github.duckasteroid.cthugha.params.UiHint;
import io.github.duckasteroid.cthugha.params.action.AbstractAction;
import io.github.duckasteroid.cthugha.params.transform.TransformParams;
import io.github.duckasteroid.cthugha.params.values.DoubleParameter;
import org.joml.Matrix4f;
import org.lwjgl.BufferUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.lwjgl.opengl.GL11.GL_RGBA;
import static org.lwjgl.opengl.GL11.GL_UNSIGNED_BYTE;

/**
 * One-shot flash effects: a PNG from the Images library, or plain white ("Flash White").
 *
 * <p>Each flash is an event drawn according to {@link #mode}. In BUFFER/BOTH it is stamped into
 * the indexed buffer once, on the next simulation step, by {@link TextureBakeRenderer} (its luma
 * mapped onto {@link #indexRange}), after which translate and blur carry and fade it. In
 * OVERLAY/BOTH it is drawn in its own colours on the screen, fully opaque for {@link #hold}
 * seconds and then fading out over {@link #fade} seconds. A new flash restarts both. Images are
 * placed by {@link #transform}; its matrix is computed once per frame, so its animations run
 * continuously and a buffer stamp lands wherever they are at that moment.</p>
 */
public class FlashPhase implements RenderPhase {

    private static final Logger LOG = LoggerFactory.getLogger(FlashPhase.class);

    public final RenderModeParameter mode = new RenderModeParameter("Mode", RenderMode.BUFFER);
    public final IndexRange indexRange = new IndexRange();
    public final DoubleParameter hold = new DoubleParameter("Hold", 0.0, 10.0, 0.5);
    public final DoubleParameter fade = new DoubleParameter("Fade", 0.0, 10.0, 1.0);
    public final TransformParams transform = new TransformParams("Transform");

    private final RandomImageSource imageSource = new RandomImageSource(Paths.get("images"));
    private TextureBakeRenderer renderer;
    private Texture flashWhiteTex;
    /**
     * Uploaded flash textures by image, LRU-evicted (GL thread only). Creating a texture costs a
     * near-constant ~15ms of driver time regardless of image size — a dropped frame per flash, and
     * flashes are often beat-triggered — so each image is uploaded once and then reused.
     */
    private final Map<Path, Texture> flashCache = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Path, Texture> eldest) {
            if (size() <= MAX_CACHED_FLASHES) return false;
            if (eldest.getValue() == current) current = null;
            eldest.getValue().dispose();
            return true;
        }
    };
    private static final int MAX_CACHED_FLASHES = 48;

    /** The texture of the latest flash (GL thread only). */
    private Texture current;
    /** Set when a flash still has to be stamped into the buffer (GL thread only). */
    private boolean stampPending = false;
    private final FlashTimer overlayTimer = new FlashTimer();
    private final Matrix4f placement = new Matrix4f();
    private float aspect = 1f;
    private RenderActionQueue renderActions;

    @Override
    public void init(RenderContext ctx) throws IOException {
        ByteBuffer whitePx = BufferUtils.createByteBuffer(4);
        whitePx.put((byte) 0xFF).put((byte) 0xFF).put((byte) 0xFF).put((byte) 0xFF).flip();
        flashWhiteTex = new Texture();
        flashWhiteTex.setInternalFormat(GL_RGBA);
        flashWhiteTex.setImageFormat(GL_RGBA);
        flashWhiteTex.setDataType(GL_UNSIGNED_BYTE);
        flashWhiteTex.setFilter(Filter.NEAREST);
        flashWhiteTex.generate(1, 1, whitePx);

        renderer = new TextureBakeRenderer();
        renderer.init(ctx);
    }

    @Override
    public void frameUpdate(RenderContext ctx) {
        aspect = PhaseConfig.aspect(ctx);
        transform.applyTo(placement.identity(), aspect);
    }

    @Override
    public void indexedRender(RenderContext ctx) {
        if (!stampPending) return;
        stampPending = false;
        if (current == null || !mode.inBuffer()) return;
        renderer.setTexture(current);
        renderer.setOutput(TextureBakeRenderer.Output.INDEX)
                .setTransform(placement)
                .setFlipY(false)
                .setIndexRange(indexRange.low.value, indexRange.high.value)
                .clearColorShaping()
                .setBlend(BlendMode.NORMAL, 1.0)
                .doRender(ctx);
    }

    @Override
    public void screenRender(RenderContext ctx) {
        if (current == null || !mode.onScreen()) return;
        double opacity = overlayTimer.opacity(System.nanoTime(), hold.value, fade.value);
        if (opacity <= 0) return;
        renderer.setTexture(current);
        renderer.setOutput(TextureBakeRenderer.Output.RGBA)
                .setTransform(placement)
                .setFlipY(false)
                .clearColorShaping()
                .setBlend(BlendMode.NORMAL, opacity)
                .doRender(ctx);
    }

    @Override
    public void registerActions(ParamNode imagesGroup, RenderActionQueue renderActions) {
        this.renderActions = renderActions;

        AbstractAction flashWhite = new AbstractAction("Flash White",
                ctx -> renderActions.enqueue("flashWhite", rc -> flash(flashWhiteTex)));
        flashWhite.withUiHint(UiHint.ICON, "sun");
        flashWhite.withDescription("Flashes the screen white once, drawn by the flash Mode.");
        imagesGroup.addChild(flashWhite);

        mode.withDescription("How a flash is drawn: baked into the indexed render buffer (blur and "
                + "translate then carry and fade it), as a crisp overlay in the image's own colours "
                + "that holds and then fades, or both at once.");
        imagesGroup.addChild(mode);
        indexRange.addTo(imagesGroup, mode);
        hold.withDescription("Seconds an overlay flash stays fully visible before it starts to fade.");
        imagesGroup.addChild(mode.overlayOnly(hold));
        fade.withDescription("Seconds an overlay flash takes to fade out after its hold.");
        imagesGroup.addChild(mode.overlayOnly(fade));
        transform.withDescription("Places every flash: its size, position and angle. Animations "
                + "run continuously, so each buffer flash lands wherever they are at that moment.");
        imagesGroup.addChild(transform);
    }

    /** Lists the available flash images. */
    public List<Path> imageFiles() throws IOException {
        return imageSource.imageFiles();
    }

    /** The theme folder an image belongs to, e.g. "cthugha-old-skool". */
    public String groupOf(Path image) {
        return imageSource.groupOf(image);
    }

    /**
     * Flashes the image's cached texture if it has one; otherwise decodes it on a background
     * thread and schedules only the texture upload + flash on the GL thread. Decoding a PNG on the
     * GL thread stalled whole frames for hundreds of ms — very visible when flashes are
     * beat-triggered by a binding.
     */
    public void requestFlash(Path image) {
        renderActions.enqueue("flashImage", rc -> {
            Texture cached = flashCache.get(image);
            if (cached != null) {
                flash(cached);
            } else {
                loadInBackground(image);
            }
        });
    }

    private void loadInBackground(Path image) {
        Thread.ofVirtual().name("flash-load").start(() -> {
            BufferedImage img;
            try {
                img = imageSource.loadImage(image);
            } catch (IOException e) {
                LOG.error("Error loading flash image", e);
                return;
            }
            int w = img.getWidth();
            int h = img.getHeight();
            ByteBuffer pixels = toRGBA(img);
            renderActions.enqueue("flashImageLoaded", rc -> triggerImage(image, w, h, pixels));
        });
    }

    @Override
    public void dispose() {
        if (renderer      != null) renderer.dispose();
        if (flashWhiteTex != null) flashWhiteTex.dispose();
        flashCache.values().forEach(Texture::dispose);
        flashCache.clear();
    }

    /** GL thread: uploads decoded pixels, caches the texture, and flashes it. */
    private void triggerImage(Path image, int width, int height, ByteBuffer pixels) {
        Texture tex = flashCache.get(image); // a concurrent load of the same image may have won
        if (tex == null) {
            tex = new Texture();
            tex.setInternalFormat(GL_RGBA);
            tex.setImageFormat(GL_RGBA);
            tex.setDataType(GL_UNSIGNED_BYTE);
            tex.setFilter(Filter.LINEAR);
            tex.generate(width, height, pixels);
            flashCache.put(image, tex);
        }
        flash(tex);
    }

    /** GL thread: starts a flash of {@code tex} — a buffer stamp on the next step and/or a timed overlay. */
    private void flash(Texture tex) {
        current = tex;
        stampPending = mode.inBuffer();
        overlayTimer.restart(System.nanoTime());
    }

    /** Converts image to RGBA bytes, bottom row first (GL texture order), keeping its alpha. */
    private static ByteBuffer toRGBA(BufferedImage img) {
        int w = img.getWidth();
        int h = img.getHeight();
        ByteBuffer buf = BufferUtils.createByteBuffer(w * h * 4);
        int[] row = new int[w];
        for (int y = h - 1; y >= 0; y--) {
            img.getRGB(0, y, w, 1, row, 0, w); // bulk row read; per-pixel getRGB is far slower
            for (int x = 0; x < w; x++) {
                int argb = row[x];
                buf.put((byte) (argb >> 16));
                buf.put((byte) (argb >> 8));
                buf.put((byte) argb);
                buf.put((byte) (argb >>> 24));
            }
        }
        buf.flip();
        return buf;
    }
}
