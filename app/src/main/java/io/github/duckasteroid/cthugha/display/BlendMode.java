package io.github.duckasteroid.cthugha.display;

import static org.lwjgl.opengl.GL11.GL_BLEND;
import static org.lwjgl.opengl.GL11.GL_DST_COLOR;
import static org.lwjgl.opengl.GL11.GL_ONE;
import static org.lwjgl.opengl.GL11.GL_ONE_MINUS_DST_COLOR;
import static org.lwjgl.opengl.GL11.GL_ONE_MINUS_SRC_ALPHA;
import static org.lwjgl.opengl.GL11.GL_SRC_ALPHA;
import static org.lwjgl.opengl.GL11.GL_ZERO;
import static org.lwjgl.opengl.GL11.glBlendFunc;
import static org.lwjgl.opengl.GL11.glDisable;
import static org.lwjgl.opengl.GL11.glEnable;
import static org.lwjgl.opengl.GL14.GL_FUNC_ADD;
import static org.lwjgl.opengl.GL14.GL_MAX;
import static org.lwjgl.opengl.GL14.GL_MIN;
import static org.lwjgl.opengl.GL14.glBlendEquation;

/**
 * How a {@link TextureBakeRenderer} stamp composites against what is already in the target: the
 * RGBA screen (an overlay) or the R16 indexed buffer, where it acts on the palette index value.
 * Each mode pairs fixed-function blend state ({@link #applyGlState()}) with a matching shaping of
 * the shader's output colour (the {@code uBlendMode} branch in the bake shader), so the stamp's
 * alpha keeps acting as an intensity dial under every mode. DARKEN/LIGHTEN use the MIN/MAX
 * equations, which ignore blend factors, so their fade mixes the output towards each equation's
 * identity (1 for MIN, 0 for MAX) instead.
 */
public enum BlendMode {
    NORMAL, ADD, MULTIPLY, SCREEN, DARKEN, LIGHTEN;

    /** Enables blending and sets this mode's equation and factors. */
    public void applyGlState() {
        glEnable(GL_BLEND);
        switch (this) {
            case NORMAL -> {
                glBlendEquation(GL_FUNC_ADD);
                glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
            }
            case ADD -> {
                glBlendEquation(GL_FUNC_ADD);
                glBlendFunc(GL_ONE, GL_ONE);
            }
            case MULTIPLY -> {
                glBlendEquation(GL_FUNC_ADD);
                glBlendFunc(GL_DST_COLOR, GL_ZERO);
            }
            case SCREEN -> {
                glBlendEquation(GL_FUNC_ADD);
                glBlendFunc(GL_ONE_MINUS_DST_COLOR, GL_ONE);
            }
            case DARKEN -> {
                glBlendEquation(GL_MIN);
                glBlendFunc(GL_ONE, GL_ONE);
            }
            case LIGHTEN -> {
                glBlendEquation(GL_MAX);
                glBlendFunc(GL_ONE, GL_ONE);
            }
        }
    }

    /** Restores the GL defaults the other phases expect: FUNC_ADD, alpha-over, blending off. */
    public static void resetGlState() {
        glBlendEquation(GL_FUNC_ADD);
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
        glDisable(GL_BLEND);
    }
}
