package io.github.duckasteroid.cthugha;

import com.asteroid.duck.opengl.util.blur.BlurTextureRenderer;
import com.asteroid.duck.opengl.util.renderaction.RenderActionQueue;
import com.fasterxml.jackson.databind.JsonNode;
import io.github.duckasteroid.cthugha.display.phase.FlashPhase;
import io.github.duckasteroid.cthugha.display.phase.RenderPhase;
import io.github.duckasteroid.cthugha.display.wave.WaveSystem;
import io.github.duckasteroid.cthugha.map.MapFileReader;
import io.github.duckasteroid.cthugha.map.PaletteActionContext;
import io.github.duckasteroid.cthugha.params.transform.animation.AnimationType;
import io.github.duckasteroid.cthugha.params.values.BooleanParameter;
import io.github.duckasteroid.cthugha.params.values.DoubleParameter;
import io.github.duckasteroid.cthugha.params.values.IntegerParameter;
import io.github.duckasteroid.cthugha.reference.ParamReference;
import io.github.duckasteroid.cthugha.remote.ParamSerializer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

/**
 * Covers {@link ParamReference} against the real application tree (built without a GL context
 * from {@link JCthugha#createPhases()}, as {@link ActionTreePathTest} does), including the guard that every option and every value or
 * action in it is described.
 */
class ParamReferenceTest {

    @TempDir
    Path configs;

    private JCthugha app;

    @BeforeEach
    void setUp() throws IOException {
        app = new JCthugha(configs);

        MapFileReader mockReader = mock(MapFileReader.class);
        when(mockReader.paletteFiles()).thenReturn(List.of(Path.of("maps/FAKE.MAP")));
        app.reader = mockReader;

        FlashPhase flashSpy = spy(new FlashPhase());
        doReturn(List.of(Path.of("images/FAKE.PNG"))).when(flashSpy).imageFiles();
        app.flashPhase = flashSpy;

        PaletteActionContext ctx = mock(PaletteActionContext.class);
        when(ctx.currentPalette()).thenReturn(null);
        when(ctx.rng()).thenReturn(new Random(0));

        BooleanParameter blurEnabled = new BooleanParameter("Enabled", true);
        IntegerParameter blurKernelSize = new IntegerParameter(
                "Kernel Size", BlurTextureRenderer.MIN_KERNEL_SIZE, BlurTextureRenderer.MAX_KERNEL_SIZE, 5);
        DoubleParameter blurFade = new DoubleParameter("Softening", 0.0, 1.0, 0.99);
        BooleanParameter fullscreenEnabled = new BooleanParameter("Fullscreen", false);

        ActionTreeBuilder.Callbacks noOp = new ActionTreeBuilder.Callbacks() {
            @Override public void rebuildTranslateMap() {}
            @Override public void markPaletteDirty() {}
            @Override public void screenshot() {}
            @Override public void startRecording() {}
            @Override public void stopRecording() {}
            @Override public void exitApplication() {}
        };

        // The app's own phase list (with the spied FlashPhase), so every phase's nodes are covered.
        List<RenderPhase> phases = app.createPhases();
        new ActionTreeBuilder(app, ctx, new RenderActionQueue(), blurEnabled, blurKernelSize, blurFade,
                fullscreenEnabled, noOp).build(phases);
        app.resetToDefaults();
    }

    private JsonNode build(boolean live) {
        return new ParamReference(app, app.bindings, null).build(live);
    }

    private static JsonNode entry(JsonNode doc, String path) {
        for (JsonNode e : doc.get("entries")) {
            if (e.get("path").asText().equals(path)) return e;
        }
        return fail("no entry for " + path);
    }

    private static JsonNode template(JsonNode doc, String kind) {
        for (JsonNode t : doc.get("templates")) {
            if (t.get("kind").asText().equals(kind)) return t;
        }
        return fail("no template " + kind);
    }

    @Test
    void entriesAreKeyedByUniqueFullPath() {
        JsonNode doc = build(false);
        Set<String> seen = new HashSet<>();
        for (JsonNode e : doc.get("entries")) {
            assertTrue(seen.add(e.get("path").asText()), "duplicate path " + e.get("path"));
        }
        assertEquals("ACTION", entry(doc, "Wave/New Wave").get("type").asText());
        assertEquals("CONTAINER", entry(doc, "Wave/Oscilloscope 1").get("type").asText());
    }

    @Test
    void valueEntriesCarryTheirContract() {
        JsonNode zoom = entry(build(false), "Wave/Oscilloscope 1/Transform/Zoom");
        assertEquals("DOUBLE", zoom.get("type").asText());
        assertEquals(0.25, zoom.get("min").asDouble(), 1e-9);
        assertEquals(4.0, zoom.get("max").asDouble(), 1e-9);
        assertEquals(1.0, zoom.get("default").asDouble(), 1e-9);
        assertEquals("geometric", zoom.get("scale").asText());
        assertTrue(zoom.get("animatable").asBoolean());
        assertTrue(zoom.get("persisted").asBoolean());
        assertTrue(zoom.get("keys").isArray());
        assertFalse(zoom.has("value"), "live state must be opt-in");

        JsonNode newType = entry(build(false), "Wave/New Type");
        assertEquals("ENUM", newType.get("type").asText());
        assertEquals(WaveSystem.WaveType.values().length, newType.get("options").size());
        assertFalse(newType.get("persisted").asBoolean(), "New Type is withNoPersist()");
    }

    @Test
    void actionsHaveNoRangeOrLiveValue() {
        JsonNode action = entry(build(true), "Wave/New Wave");
        assertFalse(action.has("min"));
        assertFalse(action.has("default"));
        assertFalse(action.has("value"));
    }

    @Test
    void liveOptionAddsLiveState() {
        String path = "Wave/Oscilloscope 1/Transform/Rotation";
        JsonNode live = entry(build(true), path);
        // Same shape as GET /api/v1/params reports for the leaf.
        JsonNode serialized = new ParamSerializer(app.bindings)
                .serialize(app.getChild(path.split("/")).orElseThrow());
        assertEquals(serialized.get("value"), live.get("value"));
        assertEquals(serialized.get("controlled"), live.get("controlled"));

        JsonNode contract = entry(build(false), path);
        assertFalse(contract.has("value"));
        assertFalse(contract.has("controlled"));
    }

    @Test
    void templatesCoverEveryKindAndOption() {
        JsonNode doc = build(false);

        JsonNode wave = template(doc, "wave");
        assertEquals("Wave", wave.get("parents").get(0).asText());
        assertEquals(WaveSystem.WaveType.values().length, wave.get("options").size());
        assertEquals("{parent}/New Wave", wave.get("create").get(1).get("path").asText());
        JsonNode spectrum = wave.get("options").get(WaveSystem.WaveType.SPECTRUM.ordinal());
        assertEquals("SPECTRUM", spectrum.get("name").asText());
        assertTrue(spectrum.get("entries").size() > 0);

        JsonNode animation = template(doc, "animation");
        assertEquals(AnimationType.values().length, animation.get("options").size());
        List<String> parents = new ArrayList<>();
        animation.get("parents").forEach(p -> parents.add(p.asText()));
        assertTrue(parents.contains("Wave/Oscilloscope 1/Transform/Animations"), parents.toString());

        JsonNode generator = template(doc, "generator");
        assertEquals(app.translateSource.getSources().size(), generator.get("options").size());
        List<String> registries = new ArrayList<>();
        generator.get("parents").forEach(p -> registries.add(p.asText()));
        assertTrue(registries.size() >= 2, "main table and pulse layer: " + registries);
    }

    @Test
    void buildingTheReferenceLeavesTheLiveTreeUnchanged() {
        ParamSerializer serializer = new ParamSerializer(app.bindings);
        String before = serializer.serialize(app).toString();
        int waves = app.waveSystem.instances().size();

        build(true);

        assertEquals(waves, app.waveSystem.instances().size());
        assertEquals(before, serializer.serialize(app).toString());
    }

    /**
     * Every remote-visible value and action, in the live tree and in every template option, and
     * every template option itself, has a description — so the reference never offers an agent or
     * a person something it can't explain.
     */
    @Test
    void everyValueActionAndOptionIsDescribed() {
        JsonNode doc = build(false);
        List<String> missing = new ArrayList<>();
        for (JsonNode e : doc.get("entries")) {
            checkDescribed(e, e.get("path").asText(), missing);
        }
        for (JsonNode t : doc.get("templates")) {
            String kind = t.get("kind").asText();
            if (!t.hasNonNull("description")) missing.add("template " + kind);
            for (JsonNode o : t.get("options")) {
                String where = kind + " option " + o.get("name").asText();
                if (!o.hasNonNull("description") || o.get("description").asText().isBlank()) {
                    missing.add(where);
                }
                for (JsonNode e : o.get("entries")) {
                    checkDescribed(e, where + ": " + e.get("path").asText(), missing);
                }
            }
        }
        assertTrue(missing.isEmpty(), missing.size() + " undescribed:\n  " + String.join("\n  ", missing));
    }

    private static void checkDescribed(JsonNode e, String where, List<String> missing) {
        if (e.get("type").asText().equals("CONTAINER")) return;
        if (!e.hasNonNull("description") || e.get("description").asText().isBlank()) missing.add(where);
    }
}
