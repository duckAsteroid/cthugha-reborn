package io.github.duckasteroid.cthugha.display;

import com.asteroid.duck.opengl.util.RenderContext;
import com.asteroid.duck.opengl.util.RenderedItem;
import com.asteroid.duck.opengl.util.geom.Rectangle;
import com.asteroid.duck.opengl.util.resources.shader.ShaderProgram;
import com.asteroid.duck.opengl.util.resources.shader.ShaderSource;
import com.asteroid.duck.opengl.util.resources.shader.Uniform;
import com.asteroid.duck.opengl.util.resources.texture.Texture;
import com.asteroid.duck.opengl.util.resources.texture.TextureUnit;
import org.joml.Matrix4f;

import java.io.IOException;

/**
 * Stamps an RGBA texture onto a quad — the one path every texture-based element (quote text,
 * flash images, the video) uses to draw itself, into the indexed buffer or onto the screen.
 *
 * <p>Per stamp, in order:</p>
 * <ol>
 *   <li><b>Placement</b> — the full-screen quad is moved by {@link #setTransform} (NDC space;
 *       identity = full-screen stretch); {@link #setFlipY} flips the texture for top-down sources
 *       such as decoded video frames.</li>
 *   <li><b>Colour shaping</b> — {@link ColorMode}, invert, then a vignette that darkens towards
 *       the edges ({@link #setColorShaping}); the defaults leave the colour unchanged.</li>
 *   <li><b>Output</b> — {@link Output#RGBA} keeps the shaped colour (a screen overlay);
 *       {@link Output#INDEX} takes its luma and writes {@code mix(low, high, luma)}
 *       ({@link #setIndexRange}) to the red channel, the normalised palette index the R16 buffer
 *       holds.</li>
 *   <li><b>Blend</b> — {@link BlendMode} GL state plus the matching output shaping, with the
 *       source's alpha times {@link #setAlpha} as the intensity. The renderer sets the blend
 *       state itself and restores the GL defaults afterwards.</li>
 * </ol>
 *
 * <p>Settings persist between calls, so each caller sets every value it cares about before each
 * {@link #doRender}. The texture is not owned by this renderer.</p>
 */
public class TextureBakeRenderer implements RenderedItem {

    /** What the stamp writes: a palette index (into the R16 buffer) or RGBA colour (onto the screen). */
    public enum Output { INDEX, RGBA }

    // language=GLSL
    private static final String VERT = """
            #version 330 core
            uniform mat4 uTransform;
            uniform bool uFlipY;
            in vec2 screenPosition;
            in vec2 texturePosition;
            out vec2 vTex;
            void main() {
                vTex = vec2(texturePosition.x, uFlipY ? 1.0 - texturePosition.y : texturePosition.y);
                gl_Position = uTransform * vec4(screenPosition, 0.0, 1.0);
            }
            """;

    // language=GLSL
    private static final String FRAG = """
            #version 330 core
            uniform sampler2D uSrc;
            uniform float uAlpha;
            uniform int uColorMode; // ColorMode ordinal: 0 COLOR, 1 GRAYSCALE, 2 BLACK_WHITE
            uniform bool uInvert;
            uniform float uAspect;
            uniform float uVigRadius;
            uniform float uVigDarkness;
            uniform bool uIndexed;
            uniform float uIndexLow;
            uniform float uIndexHigh;
            uniform int uBlendMode; // BlendMode ordinal: 0 NORMAL, 1 ADD, 2 MULTIPLY, 3 SCREEN, 4 DARKEN, 5 LIGHTEN
            in vec2 vTex;
            out vec4 fragColor;
            const vec3 LUMA = vec3(0.299, 0.587, 0.114);
            void main() {
                vec4 c = texture(uSrc, vTex);
                vec3 rgb = c.rgb;
                if (uColorMode == 1) {
                    rgb = vec3(dot(rgb, LUMA));
                } else if (uColorMode == 2) {
                    rgb = vec3(step(0.5, dot(rgb, LUMA)));
                }
                if (uInvert) {
                    rgb = vec3(1.0) - rgb;
                }
                vec2 centred = (vTex - 0.5) * vec2(uAspect, 1.0);
                float vig = 1.0 - smoothstep(uVigRadius * 0.5, uVigRadius, length(centred));
                rgb *= mix(1.0, vig, uVigDarkness);

                if (uIndexed) {
                    rgb = vec3(mix(uIndexLow, uIndexHigh, dot(rgb, LUMA)));
                }

                // Fixed-function blending (BlendMode.applyGlState) does the compositing; this only
                // shapes the value handed to it so uAlpha fades the stamp under every mode.
                float outAlpha = c.a * uAlpha;
                vec3 outColor;
                if (uBlendMode == 1 || uBlendMode == 3) {
                    outColor = rgb * outAlpha;                 // ADD, SCREEN: no src alpha factor
                } else if (uBlendMode == 2 || uBlendMode == 4) {
                    outColor = mix(vec3(1.0), rgb, outAlpha);  // MULTIPLY, DARKEN: fade to identity 1
                } else if (uBlendMode == 5) {
                    outColor = mix(vec3(0.0), rgb, outAlpha);  // LIGHTEN: fade to identity 0
                } else {
                    outColor = rgb;                            // NORMAL: alpha-over
                }
                fragColor = vec4(outColor, outAlpha);
            }
            """;

    private ShaderProgram shader;
    private TextureUnit srcUnit;
    private Rectangle quad;

    private Uniform<Matrix4f> uTransform;
    private Uniform<Boolean> uFlipY;
    private Uniform<Float> uAlpha;
    private Uniform<Integer> uColorMode;
    private Uniform<Boolean> uInvert;
    private Uniform<Float> uAspect;
    private Uniform<Float> uVigRadius;
    private Uniform<Float> uVigDarkness;
    private Uniform<Boolean> uIndexed;
    private Uniform<Float> uIndexLow;
    private Uniform<Float> uIndexHigh;
    private Uniform<Integer> uBlendMode;

    private final Matrix4f transform = new Matrix4f();
    private boolean flipY = false;
    private Output output = Output.INDEX;
    private float indexLow = 0f;
    private float indexHigh = 1f;
    private ColorMode colorMode = ColorMode.COLOR;
    private boolean invert = false;
    private float aspect = 1f;
    private float vigRadius = 0.75f;
    private float vigDarkness = 0f;
    private BlendMode blendMode = BlendMode.NORMAL;
    private float alpha = 1f;

    @Override
    public void init(RenderContext ctx) throws IOException {
        shader = ShaderProgram.compile(
                ShaderSource.fromClass(VERT, TextureBakeRenderer.class),
                ShaderSource.fromClass(FRAG, TextureBakeRenderer.class),
                null);
        shader.use(ctx);
        uTransform = shader.uniforms().get("uTransform", Matrix4f.class);
        uFlipY = shader.uniforms().get("uFlipY", Boolean.class);
        uAlpha = shader.uniforms().get("uAlpha", Float.class);
        uColorMode = shader.uniforms().get("uColorMode", Integer.class);
        uInvert = shader.uniforms().get("uInvert", Boolean.class);
        uAspect = shader.uniforms().get("uAspect", Float.class);
        uVigRadius = shader.uniforms().get("uVigRadius", Float.class);
        uVigDarkness = shader.uniforms().get("uVigDarkness", Float.class);
        uIndexed = shader.uniforms().get("uIndexed", Boolean.class);
        uIndexLow = shader.uniforms().get("uIndexLow", Float.class);
        uIndexHigh = shader.uniforms().get("uIndexHigh", Float.class);
        uBlendMode = shader.uniforms().get("uBlendMode", Integer.class);
        srcUnit = ctx.getResourceManager().nextTextureUnit();
        srcUnit.useInShader(shader, "uSrc");
        quad = new Rectangle(ctx, "screenPosition", "texturePosition");
        quad.getVertexArrayObject().bind(ctx);
        quad.getVertexBufferObject().setup(shader);
    }

    /** Binds {@code t} as the stamp source (on this renderer's own texture unit). */
    public void setTexture(Texture t) {
        srcUnit.bind(t);
    }

    /** Places the quad: an NDC-space matrix, identity for a full-screen stretch. */
    public TextureBakeRenderer setTransform(Matrix4f m) {
        transform.set(m);
        return this;
    }

    /** Flips the texture vertically, for sources stored top row first (decoded video). */
    public TextureBakeRenderer setFlipY(boolean flip) {
        this.flipY = flip;
        return this;
    }

    public TextureBakeRenderer setOutput(Output output) {
        this.output = output;
        return this;
    }

    /** The palette range (normalised 0–1) luma maps onto in {@link Output#INDEX}. */
    public TextureBakeRenderer setIndexRange(double low, double high) {
        this.indexLow = (float) low;
        this.indexHigh = (float) high;
        return this;
    }

    /**
     * Colour shaping before output. {@code aspect} (output width / height) keeps the vignette
     * circular; {@code vigDarkness} 0 disables it.
     */
    public TextureBakeRenderer setColorShaping(ColorMode mode, boolean invert, float aspect,
                                               double vigRadius, double vigDarkness) {
        this.colorMode = mode;
        this.invert = invert;
        this.aspect = aspect;
        this.vigRadius = (float) vigRadius;
        this.vigDarkness = (float) vigDarkness;
        return this;
    }

    /** No colour shaping: the source's own colour. */
    public TextureBakeRenderer clearColorShaping() {
        return setColorShaping(ColorMode.COLOR, false, 1f, 0.75, 0.0);
    }

    public TextureBakeRenderer setBlend(BlendMode mode, double alpha) {
        this.blendMode = mode;
        this.alpha = (float) alpha;
        return this;
    }

    @Override
    public void doRender(RenderContext ctx) {
        shader.use(ctx);
        uTransform.set(transform);
        uFlipY.set(flipY);
        uAlpha.set(alpha);
        uColorMode.set(colorMode.ordinal());
        uInvert.set(invert);
        uAspect.set(aspect);
        uVigRadius.set(vigRadius);
        uVigDarkness.set(vigDarkness);
        uIndexed.set(output == Output.INDEX);
        uIndexLow.set(indexLow);
        uIndexHigh.set(indexHigh);
        uBlendMode.set(blendMode.ordinal());

        blendMode.applyGlState();
        quad.getVertexArrayObject().bind(ctx);
        quad.render(ctx);
        BlendMode.resetGlState();
    }

    @Override
    public void dispose() {
        if (quad    != null) quad.destroy();
        if (shader  != null) shader.dispose();
        if (srcUnit != null) srcUnit.dispose();
    }
}
