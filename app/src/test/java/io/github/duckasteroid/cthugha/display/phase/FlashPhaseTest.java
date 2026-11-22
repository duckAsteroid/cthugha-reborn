package io.github.duckasteroid.cthugha.display.phase;

import com.asteroid.duck.opengl.util.renderaction.RenderActionQueue;
import io.github.duckasteroid.cthugha.params.ContainerNode;
import io.github.duckasteroid.cthugha.params.Node;
import io.github.duckasteroid.cthugha.params.RenderMode;
import io.github.duckasteroid.cthugha.params.UiHint;
import io.github.duckasteroid.cthugha.screenconfig.ScreenConfigParams;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Headless tests for {@link FlashPhase}'s Images-tab parameters — no GL context required. */
class FlashPhaseTest {

    private FlashPhase phase;
    private ContainerNode images;

    @BeforeEach
    void setUp() {
        phase = new FlashPhase();
        images = new ContainerNode("Images");
        phase.registerActions(images, new RenderActionQueue());
    }

    @Test
    void registersFlashWhiteAndTheRenderModeDials() {
        assertEquals(List.of("Flash White", "Mode", "Index Low", "Index High", "Hold", "Fade", "Transform"),
                images.getChildren().map(Node::getName).toList());
    }

    @Test
    void defaultsLeaveFlashesLookingAsBefore() {
        assertEquals(RenderMode.BUFFER, phase.mode.mode());
        assertEquals(0.0, phase.indexRange.low.value);
        assertEquals(1.0, phase.indexRange.high.value);
        assertEquals(0.5, phase.hold.value);
        assertEquals(1.0, phase.fade.value);
    }

    @Test
    void holdAndFadeShowOnlyForOverlayFlashes() {
        assertEquals("OVERLAY,BOTH", phase.hold.getUiHints().get(UiHint.VISIBLE_WHEN_VALUES));
        assertEquals("OVERLAY,BOTH", phase.fade.getUiHints().get(UiHint.VISIBLE_WHEN_VALUES));
        assertEquals("BUFFER,BOTH", phase.indexRange.low.getUiHints().get(UiHint.VISIBLE_WHEN_VALUES));
    }

    @Test
    void screenConfigRoundTripsTheNewParameters() {
        phase.mode.setEnumeration(RenderMode.BOTH);
        phase.indexRange.low.setValue(0.25);
        phase.indexRange.high.setValue(0.75);
        phase.hold.setValue(2.0);
        phase.fade.setValue(3.0);
        phase.transform.zoom.setValue(0.5);
        ScreenConfigParams.Snapshot snapshot = ScreenConfigParams.capture(images);

        phase.mode.setEnumeration(RenderMode.BUFFER);
        phase.indexRange.low.setValue(0.0);
        phase.indexRange.high.setValue(1.0);
        phase.hold.setValue(0.5);
        phase.fade.setValue(1.0);
        phase.transform.zoom.setValue(1.0);
        ScreenConfigParams.apply(images, snapshot);

        assertEquals(RenderMode.BOTH, phase.mode.mode());
        assertEquals(0.25, phase.indexRange.low.value);
        assertEquals(0.75, phase.indexRange.high.value);
        assertEquals(2.0, phase.hold.value);
        assertEquals(3.0, phase.fade.value);
        assertEquals(0.5, phase.transform.zoom.value, 1e-9);
    }
}
