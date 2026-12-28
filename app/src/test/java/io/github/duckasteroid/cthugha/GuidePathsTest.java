package io.github.duckasteroid.cthugha;

import io.github.duckasteroid.cthugha.eventlog.EventLog;
import io.github.duckasteroid.cthugha.feedback.FeedbackNode;
import io.github.duckasteroid.cthugha.mcp.Guide;
import io.github.duckasteroid.cthugha.params.Node;
import io.github.duckasteroid.cthugha.display.phase.VideoPhase;
import io.github.duckasteroid.cthugha.video.VideoLibrary;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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
 * Every parameter path the agent guide ({@link Guide}) names in backticks exists in the real
 * application tree, so renaming or removing a parameter the guide talks about fails the build.
 */
class GuidePathsTest {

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

        Path videos = Files.createDirectories(configs.resolve("videos"));
        Files.writeString(videos.resolve("manifest.json"),
                "{\"videos\":[{\"file\":\"a.mp4\",\"title\":\"A\",\"tags\":[]}]}");
        Files.writeString(videos.resolve("a.mp4"), "");
        app.videoPhase = new VideoPhase(new VideoLibrary(videos));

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
        app.addChild(new FeedbackNode(new EventLog(), Map::of, configs.resolve("preferences.md")));
    }

    private static final Pattern CODE = Pattern.compile("`([^`]+)`");
    private static final Pattern PATH = Pattern.compile(
            "(Wave|Audio|Tab|Render|Images|Videos|Quotes|Configs|Feedback|General)(/[^`(),:]+)?");

    @Test
    void everyPathTheGuideNamesExists() {
        List<String> missing = new ArrayList<>();
        int checked = 0;
        for (String topic : Guide.TOPICS) {
            Matcher m = CODE.matcher(Guide.topic(topic));
            while (m.find()) {
                String span = m.group(1);
                if (!PATH.matcher(span).matches()) continue;
                checked++;
                java.util.Optional<Node> node = app.getChild(span.split("/"));
                if (node.isEmpty()) missing.add(topic + ": " + span);
            }
        }
        assertTrue(checked > 40, "the guide names its paths in backticks (" + checked + " found)");
        assertTrue(missing.isEmpty(), "paths in the guide that don't exist: " + missing);
    }

    @Test
    void everyTopicHasASummary() {
        Guide.index().forEach((topic, summary) -> assertFalse(summary.isBlank(), topic + " has no '> ' summary line"));
    }
}
