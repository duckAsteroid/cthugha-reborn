package io.github.duckasteroid.cthugha.display.phase;

import com.asteroid.duck.opengl.util.resources.font.FontTexture;
import com.asteroid.duck.opengl.util.resources.font.GlyphData;
import org.joml.Matrix4f;

/**
 * Layout maths for {@link QuotePhase}: where the quote and its attribution sit, and the model
 * matrices that place them on screen under a transform composed in NDC.
 * <p>
 * Text is laid out in <em>text space</em>: the pixel space of render-core's
 * {@code StringRenderer} vertices, y down, with the quote line's baseline datum at the origin.
 * The renderer draws each vertex at {@code projection * model * v}, where {@code projection} is
 * the orthographic pixel projection it froze at init. To place text with an NDC transform
 * {@code T} (as built by {@code TransformParams.applyTo}), the model matrix is
 * {@code projection⁻¹ · T · L}, where {@code L} maps text space to NDC with the pivot box's
 * centre at (0, 0) and the projection's own pixel scale. The projection then cancels, so the
 * text lands at {@code T · L · v}: centred on screen at its normal size, and turned, scaled and
 * moved by {@code T} about the pivot box's centre, exactly as a wave is.
 */
final class QuoteLayout {

    private QuoteLayout() {
    }

    /** Axis-aligned box in text space (pixels, y down). */
    record Box(float minX, float minY, float maxX, float maxY) {

        static final Box EMPTY = new Box(0f, 0f, 0f, 0f);

        float centreX() {
            return (minX + maxX) / 2f;
        }

        float centreY() {
            return (minY + maxY) / 2f;
        }

        Box translate(float dx, float dy) {
            return new Box(minX + dx, minY + dy, maxX + dx, maxY + dy);
        }

        Box union(Box other) {
            return new Box(Math.min(minX, other.minX), Math.min(minY, other.minY),
                    Math.max(maxX, other.maxX), Math.max(maxY, other.maxY));
        }
    }

    /**
     * Bounds of one line of {@code text} as {@code FontTexture.computeVertexData} lays it out:
     * the baseline datum at the origin, each glyph's quad at {@code rawBounds(cursor)}, the cursor
     * advancing by each glyph's advance. Characters the font lacks take no space.
     */
    static Box lineBounds(FontTexture font, CharSequence text) {
        Box box = null;
        int cursorX = 0;
        for (int i = 0; i < text.length(); i++) {
            GlyphData glyph = font.getGlyph(text.charAt(i));
            if (glyph == null) continue;
            java.awt.Rectangle r = glyph.rawBounds(new java.awt.Point(cursorX, 0));
            Box glyphBox = new Box(r.x, r.y, r.x + r.width, r.y + r.height);
            box = box == null ? glyphBox : box.union(glyphBox);
            cursorX += glyph.advance();
        }
        return box == null ? Box.EMPTY : box;
    }

    /**
     * Offset from the quote's origin to the attribution's, in text space: a {@code gap} above or
     * below the quote's box, aligned left, centre or right with it.
     *
     * @param position "above", otherwise below
     * @param align    "left", "right", otherwise centre
     */
    static float[] attributionOffset(Box quote, Box attribution, float gap, String position, String align) {
        float dy = "above".equalsIgnoreCase(position)
                ? quote.minY() - gap - attribution.maxY()
                : quote.maxY() + gap - attribution.minY();
        float dx = switch (align.toLowerCase()) {
            case "left" -> quote.minX() - attribution.minX();
            case "right" -> quote.maxX() - attribution.maxX();
            default -> quote.centreX() - attribution.centreX();
        };
        return new float[] {dx, dy};
    }

    /**
     * The model matrix for text whose text-space origin is at {@code originX, originY}.
     *
     * @param projection the renderer's orthographic pixel projection
     * @param ndcTransform the element's transform, composed in NDC
     * @param pivot the box, in text space, whose centre sits at the screen centre and is the pivot
     * @param originX x of this text's origin in text space (the attribution's offset; 0 for the quote)
     * @param originY y of this text's origin in text space
     */
    static Matrix4f model(Matrix4f projection, Matrix4f ndcTransform, Box pivot, float originX, float originY) {
        Matrix4f textToNdc = new Matrix4f()
                .scale(projection.m00(), projection.m11(), 0f) // pixel scale of the projection; flattens z
                .translate(originX - pivot.centreX(), originY - pivot.centreY(), 0f);
        return new Matrix4f(projection).invert().mul(ndcTransform).mul(textToNdc);
    }
}
