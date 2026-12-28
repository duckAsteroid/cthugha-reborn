package io.github.duckasteroid.cthugha.display.phase;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.duckasteroid.cthugha.params.transform.TransformParams;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.junit.jupiter.api.Test;

/** The composed quote transform, without a GL context. */
class QuoteLayoutTest {

    private static final float EPS = 1e-4f;
    private static final int WIDTH = 1920;
    private static final int HEIGHT = 1080;
    private static final float ASPECT = (float) WIDTH / HEIGHT;
    /** The pixel projection render-core's StringRenderer uses: GLWindow.ortho(). */
    private static final Matrix4f PROJECTION = new Matrix4f().ortho(0, WIDTH, HEIGHT, 0, -1f, 1f);

    /** A quote line wider than the screen, baseline at 0 (glyphs above it, y down). */
    private static final QuoteLayout.Box QUOTE = new QuoteLayout.Box(-2f, -40f, 2400f, 12f);
    /** An attribution line, in its own text space. */
    private static final QuoteLayout.Box ATTRIBUTION = new QuoteLayout.Box(0f, -20f, 300f, 5f);

    /** Where a text-space point lands in NDC, as the renderer's vertex shader places it (z = 1 there). */
    private static Vector4f ndc(Matrix4f model, float x, float y) {
        Vector4f v = new Vector4f(x, y, 1f, 1f);
        PROJECTION.mul(model, new Matrix4f()).transform(v);
        return v.div(v.w);
    }

    private static Matrix4f ndcTransform(TransformParams transform) {
        return transform.applyTo(new Matrix4f(), ASPECT);
    }

    @Test
    void untransformedQuoteIsCentredAtItsPixelSize() {
        Matrix4f model = QuoteLayout.model(PROJECTION, new Matrix4f(), QUOTE, 0f, 0f);

        Vector4f centre = ndc(model, QUOTE.centreX(), QUOTE.centreY());
        assertEquals(0f, centre.x, EPS);
        assertEquals(0f, centre.y, EPS);

        // 192 px right of centre is a tenth of the 1920-px width: 0.2 in NDC; 54 px down is -0.1.
        Vector4f offset = ndc(model, QUOTE.centreX() + 192f, QUOTE.centreY() + 54f);
        assertEquals(0.2f, offset.x, EPS);
        assertEquals(-0.1f, offset.y, EPS);
    }

    @Test
    void centreStaysFixedUnderRotationAndZoom() {
        TransformParams transform = new TransformParams("Transform");
        transform.rotation.setValue(30.0);
        transform.zoom.setValue(2.0);
        Matrix4f model = QuoteLayout.model(PROJECTION, ndcTransform(transform), QUOTE, 0f, 0f);

        Vector4f centre = ndc(model, QUOTE.centreX(), QUOTE.centreY());
        assertEquals(0f, centre.x, EPS);
        assertEquals(0f, centre.y, EPS);

        // Zoom 2 doubles a distance from the centre (rotation keeps it, aspect-corrected).
        Vector4f right = ndc(model, QUOTE.centreX() + 100f, QUOTE.centreY());
        float dxPixels = right.x * WIDTH / 2f;
        float dyPixels = right.y * HEIGHT / 2f;
        assertEquals(200f, (float) Math.hypot(dxPixels, dyPixels), 0.01f);
    }

    @Test
    void centreStaysFixedUnderPerspectiveTurn() {
        TransformParams transform = new TransformParams("Transform");
        transform.perspective.turn.setValue(60.0);
        Matrix4f model = QuoteLayout.model(PROJECTION, ndcTransform(transform), QUOTE, 0f, 0f);

        Vector4f centre = ndc(model, QUOTE.centreX(), QUOTE.centreY());
        assertEquals(0f, centre.x, EPS);
        assertEquals(0f, centre.y, EPS);
    }

    @Test
    void translationMovesTheQuoteByTheSameNdcAmountAsAnyElement() {
        TransformParams transform = new TransformParams("Transform");
        transform.translate.x.setValue(0.5);
        transform.translate.y.setValue(-0.25);
        Matrix4f ndc = ndcTransform(transform);
        Matrix4f model = QuoteLayout.model(PROJECTION, ndc, QUOTE, 0f, 0f);

        Vector4f centre = ndc(model, QUOTE.centreX(), QUOTE.centreY());
        Vector4f elementOrigin = ndc.transform(new Vector4f(0f, 0f, 0f, 1f));
        assertEquals(elementOrigin.x, centre.x, EPS);
        assertEquals(elementOrigin.y, centre.y, EPS);
        assertEquals(0.5f, centre.x, EPS);
        assertEquals(-0.25f, centre.y, EPS);
    }

    @Test
    void blockPivotCentresQuoteAndAttributionTogether() {
        float[] offset = QuoteLayout.attributionOffset(QUOTE, ATTRIBUTION, 10f, "below", "center");
        QuoteLayout.Box attr = ATTRIBUTION.translate(offset[0], offset[1]);
        QuoteLayout.Box block = QUOTE.union(attr);

        TransformParams transform = new TransformParams("Transform");
        transform.rotation.setValue(90.0);
        Matrix4f ndc = ndcTransform(transform);
        Matrix4f quoteModel = QuoteLayout.model(PROJECTION, ndc, block, 0f, 0f);
        Matrix4f attrModel = QuoteLayout.model(PROJECTION, ndc, block, offset[0], offset[1]);

        Vector4f blockCentre = ndc(quoteModel, block.centreX(), block.centreY());
        assertEquals(0f, blockCentre.x, EPS);
        assertEquals(0f, blockCentre.y, EPS);

        // The attribution moves rigidly with the quote: a point of its own text space lands where
        // the same point, offset into the quote's text space, does.
        Vector4f viaAttr = ndc(attrModel, 150f, -5f);
        Vector4f viaQuote = ndc(quoteModel, 150f + offset[0], -5f + offset[1]);
        assertEquals(viaQuote.x, viaAttr.x, EPS);
        assertEquals(viaQuote.y, viaAttr.y, EPS);
    }

    @Test
    void attributionSitsBelowOrAboveAndAligns() {
        float[] below = QuoteLayout.attributionOffset(QUOTE, ATTRIBUTION, 10f, "below", "center");
        QuoteLayout.Box placed = ATTRIBUTION.translate(below[0], below[1]);
        assertEquals(QUOTE.maxY() + 10f, placed.minY(), EPS);
        assertEquals(QUOTE.centreX(), placed.centreX(), EPS);

        float[] above = QuoteLayout.attributionOffset(QUOTE, ATTRIBUTION, 10f, "above", "right");
        placed = ATTRIBUTION.translate(above[0], above[1]);
        assertEquals(QUOTE.minY() - 10f, placed.maxY(), EPS);
        assertEquals(QUOTE.maxX(), placed.maxX(), EPS);

        float[] left = QuoteLayout.attributionOffset(QUOTE, ATTRIBUTION, 10f, "below", "left");
        assertEquals(QUOTE.minX(), ATTRIBUTION.translate(left[0], left[1]).minX(), EPS);
    }
}
