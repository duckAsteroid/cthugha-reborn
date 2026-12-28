package io.github.duckasteroid.cthugha.display.phase;

import com.asteroid.duck.opengl.util.RenderContext;
import com.asteroid.duck.opengl.util.renderaction.RenderActionQueue;
import com.asteroid.duck.opengl.util.resources.font.FontTexture;
import com.asteroid.duck.opengl.util.resources.font.FontTextureFactory;
import com.asteroid.duck.opengl.util.resources.framebuffer.FrameBuffer;
import com.asteroid.duck.opengl.util.resources.texture.Filter;
import com.asteroid.duck.opengl.util.resources.texture.Texture;
import com.asteroid.duck.opengl.util.text.StringRenderer;
import io.github.duckasteroid.cthugha.JCthugha;
import io.github.duckasteroid.cthugha.config.Config;
import io.github.duckasteroid.cthugha.display.BlendMode;
import io.github.duckasteroid.cthugha.display.TextureBakeRenderer;
import io.github.duckasteroid.cthugha.params.IndexRange;
import io.github.duckasteroid.cthugha.params.ParamNode;
import io.github.duckasteroid.cthugha.params.RenderMode;
import io.github.duckasteroid.cthugha.params.RenderModeParameter;
import io.github.duckasteroid.cthugha.params.UiHint;
import io.github.duckasteroid.cthugha.params.action.AbstractAction;
import io.github.duckasteroid.cthugha.params.transform.TransformParams;
import io.github.duckasteroid.cthugha.params.values.DoubleParameter;
import io.github.duckasteroid.cthugha.quote.Constants;
import io.github.duckasteroid.cthugha.quote.Quote;
import org.joml.Matrix4f;
import org.joml.Vector4f;

import java.awt.Font;
import java.io.IOException;
import java.time.Duration;

import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL30.GL_FRAMEBUFFER;
import static org.lwjgl.opengl.GL30.GL_FRAMEBUFFER_BINDING;
import static org.lwjgl.opengl.GL30.GL_RGBA8;
import static org.lwjgl.opengl.GL30.glBindFramebuffer;

/**
 * Renders the current quote as a screen overlay (default), baked into the indexed buffer, or
 * both ({@link #mode}).
 *
 * To bake, the GL framebuffer binding is saved before rendering the text to an internal RGBA
 * offscreen FBO, then restored so {@link TextureBakeRenderer} can stamp the text's luma, mapped
 * onto {@link #indexRange}, into the render texture — no renderFBO reference needed.
 */
public class QuotePhase implements RenderPhase {

    private static final Config CFG = Config.singleton();
    private static final Matrix4f IDENTITY = new Matrix4f();

    private final JCthugha cthugha;

    /** How the quote is rendered — screen overlay, baked into the indexed buffer, or both. */
    public final RenderModeParameter mode = new RenderModeParameter("Mode", RenderMode.OVERLAY);

    /** Palette range the baked text's luma maps onto (white text = Index High). */
    public final IndexRange indexRange = new IndexRange();

    // Shared rigid transform applied to both the quote and its attribution, pivoting around the
    // quote's own computed anchor position (see updateLayout()/applyTransform()). Animatable via
    // the existing animation system, same as wave renderer transforms.
    public final TransformParams transform = new TransformParams("Transform");

    /** How long a newly shown quote stays on screen before expiring, in seconds. */
    public final DoubleParameter duration = new DoubleParameter("Duration", 1.0, 60.0,
            CFG.getConfigAs(Constants.SECTION, Constants.KEY_DURATION, "PT10S", Duration::parse).toMillis() / 1000.0);

    // Screen overlay renderers
    private StringRenderer quoteRenderer;
    private StringRenderer attrRenderer;
    private Quote lastQuote = null;
    /** Whether the current quote has an attribution line (a blank author draws none). */
    private boolean hasAttribution = false;
    private String attrPosition;
    private String attrAlign;

    // Auto-computed layout: quote anchor position (pixels) and the attribution's offset relative
    // to that anchor. Recomputed only when the quote text changes; the shared transform above is
    // re-applied every frame on top of this fixed anchor/offset pair.
    private float quoteX;
    private float quoteY;
    private float attrOffsetX;
    private float attrOffsetY;

    // In-buffer rendering resources
    private Texture textOverlayTex;
    private FrameBuffer textFBO;
    private TextureBakeRenderer textBaker;

    // The window size in effect when the renderers were initialised — the size baked into their
    // frozen GL projection matrix (StringRenderer sets its `projection` uniform once at init and
    // never refreshes it on resize). quoteX/quoteY must stay expressed in *this* coordinate space,
    // not the live window size, otherwise they drift out of sync with the frozen projection as the
    // window is resized: the GL viewport stretch already re-maps this fixed coordinate space onto
    // whatever the current window size is, so no resize-time recomputation is needed at all.
    private int refWidth;
    private int refHeight;

    public QuotePhase(JCthugha cthugha) {
        this.cthugha = cthugha;
    }

    @Override
    public void init(RenderContext ctx) throws IOException {
        java.awt.Rectangle win = ctx.getWindow();
        refWidth = win.width;
        refHeight = win.height;
        FontTexture quoteFont = makeFontTexture("quote", "Serif", Font.ITALIC, Constants.DEFAULT_QUOTE_SIZE, win.height);
        FontTexture attrFont  = makeFontTexture("attr",  "Serif", Font.PLAIN,  Constants.DEFAULT_ATTR_SIZE,  win.height);
        attrPosition = CFG.getConfig(Constants.SECTION, Constants.KEY_ATTR_POSITION, "below");
        attrAlign    = CFG.getConfig(Constants.SECTION, Constants.KEY_ATTR_ALIGN,    "center");

        quoteRenderer = new StringRenderer(quoteFont);
        quoteRenderer.init(ctx);
        quoteRenderer.setTextColor(new Vector4f(1f, 1f, 1f, 1f));

        attrRenderer = new StringRenderer(attrFont);
        attrRenderer.init(ctx);
        attrRenderer.setTextColor(new Vector4f(0.85f, 0.85f, 0.85f, 1f));

        // In-buffer bake resources: RGBA offscreen FBO + bake renderer
        textOverlayTex = new Texture();
        textOverlayTex.setInternalFormat(GL_RGBA8);
        textOverlayTex.setImageFormat(GL_RGBA);
        textOverlayTex.setDataType(GL_UNSIGNED_BYTE);
        textOverlayTex.setFilter(Filter.LINEAR);
        textOverlayTex.generate(win.width, win.height, 0L);
        textFBO = new FrameBuffer(textOverlayTex);

        textBaker = new TextureBakeRenderer();
        textBaker.init(ctx);
        textBaker.setTexture(textOverlayTex);
    }

    @Override
    public void indexedRender(RenderContext ctx) {
        if (!mode.inBuffer()) return;
        Quote quote = cthugha.getCurrentQuote();
        if (quote == null) return;

        syncQuoteText(quote, ctx);
        applyTransform(ctx);

        // Save current FBO binding (renderFBO bound by CthughaWindow)
        int savedFboId = glGetInteger(GL_FRAMEBUFFER_BINDING); // stack-allocated, unlike createIntBuffer

        // Render RGBA text into our offscreen FBO
        textFBO.bind();
        glClearColor(0f, 0f, 0f, 0f);
        glClear(GL_COLOR_BUFFER_BIT);
        glEnable(GL_BLEND);
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
        quoteRenderer.doRender(ctx);
        if (hasAttribution) attrRenderer.doRender(ctx);
        glDisable(GL_BLEND);
        textFBO.unbind();

        // Restore renderFBO and bake RGBA text → palette indices
        glBindFramebuffer(GL_FRAMEBUFFER, savedFboId);
        textBaker.setTexture(textOverlayTex);
        textBaker.setOutput(TextureBakeRenderer.Output.INDEX)
                .setTransform(IDENTITY) // the text is already placed in the offscreen texture
                .setFlipY(false)
                .setIndexRange(indexRange.low.value, indexRange.high.value)
                .clearColorShaping()
                .setBlend(BlendMode.NORMAL, 1.0)
                .doRender(ctx);
    }

    @Override
    public void screenRender(RenderContext ctx) {
        if (!mode.onScreen()) return;
        Quote quote = cthugha.getCurrentQuote();
        syncQuoteText(quote, ctx);
        if (quote == null) return;
        applyTransform(ctx);

        glEnable(GL_BLEND);
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
        quoteRenderer.doRender(ctx);
        if (hasAttribution) attrRenderer.doRender(ctx);
        glDisable(GL_BLEND);
    }

    @Override
    public void registerActions(ParamNode generalGroup, RenderActionQueue renderActions) {
        // Kept, but hidden from the remote UI, purely so the "B" key binding in cthugha.ini
        // (Quotes/Toggle Quote Mode) keeps working — the SPA drives the mode via the "Mode"
        // dropdown below instead.
        AbstractAction toggleMode = new AbstractAction("Toggle Quote Mode", ctx -> {
            RenderMode[] values = RenderMode.values();
            RenderMode next = values[(mode.getEnumeration().ordinal() + 1) % values.length];
            mode.setEnumeration(next);
            cthugha.notify("quote: " + (next == RenderMode.BUFFER ? "in buffer" : next.name().toLowerCase()));
        });
        toggleMode.withUiHint(UiHint.ICON, "message-square");
        toggleMode.withNoRemote();
        generalGroup.addChild(toggleMode);

        mode.withDescription("How the quote is rendered: as a screen overlay, baked into the "
                + "indexed render buffer (so blur/effects distort it), or both at once.");
        mode.withUiHint(UiHint.ICON, "message-square");
        generalGroup.addChild(mode);
        indexRange.addTo(generalGroup, mode);

        transform.withDescription("Spin, scale, or skew the quote and its attribution together as "
                + "a single rigid unit, pivoting around the quote's own auto-computed position.");
        generalGroup.addChild(transform);

        duration.withDescription("How long a quote stays on screen before disappearing, in seconds.");
        generalGroup.addChild(duration);
    }

    @Override
    public void dispose() {
        if (quoteRenderer  != null) quoteRenderer.dispose();
        if (attrRenderer   != null) attrRenderer.dispose();
        if (textBaker      != null) textBaker.dispose();
        if (textFBO        != null) textFBO.dispose();
        if (textOverlayTex != null) textOverlayTex.dispose();
    }

    private void syncQuoteText(Quote quote, RenderContext ctx) {
        if (quote == lastQuote) return;
        lastQuote = quote;
        if (quote != null) {
            updateLayout(quote);
        }
    }

    /**
     * Recomputes the quote's anchor position and the attribution's offset relative to that
     * anchor, from the reference window size ({@link #refWidth}/{@link #refHeight}) and text
     * metrics. Does not touch the renderers' transforms — that happens every frame in
     * {@link #applyTransform(RenderContext)} so the shared, animatable {@link #transform} is honoured even
     * when the quote text itself hasn't changed.
     */
    private void updateLayout(Quote quote) {
        String quoteText = quote.quote();
        hasAttribution = quote.author() != null && !quote.author().isBlank();
        String attrText  = hasAttribution ? "— " + quote.author() : "";
        quoteRenderer.setText(quoteText);
        if (hasAttribution) attrRenderer.setText(attrText); // not drawn otherwise

        FontTexture attrFont  = attrRenderer.getFontTexture();
        FontTexture quoteFont = quoteRenderer.getFontTexture();
        float quoteW = quoteFont.getWidth(quoteText);

        quoteX = (refWidth - quoteW) / 2.0f;
        quoteY = refHeight / 2.0f;

        int gap = quoteFont.getFontHeight() / 3;

        // Attribution offset relative to the quote anchor (not an absolute position) so it can be
        // applied *after* the shared transform below and move rigidly with the quote.
        if ("above".equalsIgnoreCase(attrPosition)) {
            attrOffsetY = -attrFont.getFontHeight() - gap;
        } else {
            attrOffsetY = quoteFont.getHeight(quoteText) + gap;
        }

        attrOffsetX = switch (attrAlign.toLowerCase()) {
            case "center" -> (quoteW - attrFont.getWidth(attrText)) / 2.0f;
            case "right"  -> quoteW - attrFont.getWidth(attrText);
            default       -> 0.0f;
        };
    }

    /**
     * Applies the shared {@link #transform} to both renderers as a single rigid unit, pivoting
     * around the quote's own anchor position ({@link #quoteX}, {@link #quoteY}).
     * <p>
     * The anchor translate is applied first (establishing the pivot as the new local origin),
     * then {@code transform}'s scale/shear/rotate are composed on top of it — so they act in the
     * quote's local space and the quote's own origin never moves. The attribution's position is
     * then a further local-space translate by its quote-relative offset on top of that same
     * composed matrix, so it rotates/scales/shears together with the quote around the identical
     * pivot rather than computing its own absolute, independent placement.
     */
    private void applyTransform(RenderContext ctx) {
        Matrix4f quoteModel = transform.applyTo(
                new Matrix4f().translate(quoteX, quoteY, 0.0f), PhaseConfig.aspect(ctx));
        quoteRenderer.setTransform(quoteModel);

        Matrix4f attrModel = new Matrix4f(quoteModel).translate(attrOffsetX, attrOffsetY, 0.0f);
        attrRenderer.setTransform(attrModel);
    }

    private static FontTexture makeFontTexture(String prefix, String defaultName,
                                               int defaultStyle, String defaultSize, int refHeight) {
        String name     = CFG.getConfig(Constants.SECTION, prefix + "_font", defaultName);
        String sizeStr  = CFG.getConfig(Constants.SECTION, prefix + "_size", defaultSize);
        int    size     = PhaseConfig.parseFontSize(sizeStr, refHeight);
        int    style    = PhaseConfig.parseFontStyle(CFG.getConfig(Constants.SECTION, prefix + "_style",
                fontStyleName(defaultStyle)));
        return new FontTextureFactory(new Font(name, style, size), true).createFontTexture();
    }

    private static String fontStyleName(int style) {
        return switch (style) {
            case Font.BOLD               -> "BOLD";
            case Font.ITALIC             -> "ITALIC";
            case Font.BOLD | Font.ITALIC -> "BOLD_ITALIC";
            default                      -> "PLAIN";
        };
    }
}
