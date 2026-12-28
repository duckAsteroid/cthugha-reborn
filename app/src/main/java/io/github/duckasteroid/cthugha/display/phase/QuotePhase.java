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
import io.github.duckasteroid.cthugha.params.values.EnumParameter;
import io.github.duckasteroid.cthugha.quote.Constants;
import io.github.duckasteroid.cthugha.quote.Quote;
import org.joml.Matrix4f;
import org.joml.Vector4f;

import java.awt.Font;
import java.io.IOException;
import java.time.Duration;
import java.util.Arrays;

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

    // Shared rigid transform applied to both the quote and its attribution, composed in NDC like
    // every other element's and pivoting about the centre of pivotOn's box (see applyTransform()).
    public final TransformParams transform = new TransformParams("Transform");

    /** What the transform pivots on, and what sits centred on screen. */
    public final EnumParameter<QuotePivot> pivotOn =
            new EnumParameter<>("Pivot On", Arrays.asList(QuotePivot.values()), QuotePivot.BLOCK);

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

    // Layout in text space (pixels, y down, the quote's baseline datum at the origin): the quote's
    // box, and the attribution's origin and box. Recomputed only when the quote text changes; the
    // shared transform above is re-applied every frame on top of it.
    private QuoteLayout.Box quoteBox = QuoteLayout.Box.EMPTY;
    private QuoteLayout.Box attrBox = QuoteLayout.Box.EMPTY;
    private float attrOffsetX;
    private float attrOffsetY;

    // In-buffer rendering resources
    private Texture textOverlayTex;
    private FrameBuffer textFBO;
    private TextureBakeRenderer textBaker;

    // The orthographic pixel projection the renderers froze at init (StringRenderer sets its
    // `projection` uniform once and never refreshes it). The model matrices cancel exactly this
    // projection, so the text is placed in NDC whatever the window has since been resized to.
    private Matrix4f projection;

    public QuotePhase(JCthugha cthugha) {
        this.cthugha = cthugha;
    }

    @Override
    public void init(RenderContext ctx) throws IOException {
        java.awt.Rectangle win = ctx.getWindow();
        projection = new Matrix4f(ctx.ortho());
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
                + "a single rigid unit. The quote is centred on screen, and Pivot (0,0) is the centre "
                + "of what Pivot On names; Pivot and Translation are in screen units as on every "
                + "other element, (0,0) the screen centre and ±1 the edges.");
        generalGroup.addChild(transform);

        pivotOn.withDescription("What sits centred on screen and the transform turns and scales "
                + "about: BLOCK is the quote and its attribution together, QUOTE the quote line alone "
                + "(the attribution then swings round it). The same when there is no attribution.");
        generalGroup.addChild(pivotOn);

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
     * Recomputes the quote's box and the attribution's origin and box in text space, from the
     * text metrics. Does not touch the renderers' transforms — that happens every frame in
     * {@link #applyTransform(RenderContext)} so the shared, animatable {@link #transform} is
     * honoured even when the quote text itself hasn't changed.
     */
    private void updateLayout(Quote quote) {
        String quoteText = quote.quote();
        hasAttribution = quote.author() != null && !quote.author().isBlank();
        String attrText  = hasAttribution ? "— " + quote.author() : "";
        quoteRenderer.setText(quoteText);
        if (hasAttribution) attrRenderer.setText(attrText); // not drawn otherwise

        FontTexture quoteFont = quoteRenderer.getFontTexture();
        quoteBox = QuoteLayout.lineBounds(quoteFont, quoteText);
        if (hasAttribution) {
            QuoteLayout.Box attrLine = QuoteLayout.lineBounds(attrRenderer.getFontTexture(), attrText);
            float gap = quoteFont.getFontHeight() / 3f;
            float[] offset = QuoteLayout.attributionOffset(quoteBox, attrLine, gap, attrPosition, attrAlign);
            attrOffsetX = offset[0];
            attrOffsetY = offset[1];
            attrBox = attrLine.translate(attrOffsetX, attrOffsetY);
        } else {
            attrOffsetX = 0f;
            attrOffsetY = 0f;
            attrBox = QuoteLayout.Box.EMPTY;
        }
    }

    /**
     * Applies the shared {@link #transform}, composed in NDC, to both renderers as a single rigid
     * unit: the box {@link #pivotOn} names is centred on screen and is what the transform turns
     * and scales about, and the attribution keeps its place relative to the quote.
     */
    private void applyTransform(RenderContext ctx) {
        QuoteLayout.Box pivot = hasAttribution && pivotOn.getEnumeration() == QuotePivot.BLOCK
                ? quoteBox.union(attrBox)
                : quoteBox;
        Matrix4f ndc = transform.applyTo(new Matrix4f(), PhaseConfig.aspect(ctx));
        quoteRenderer.setTransform(QuoteLayout.model(projection, ndc, pivot, 0f, 0f));
        attrRenderer.setTransform(QuoteLayout.model(projection, ndc, pivot, attrOffsetX, attrOffsetY));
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
