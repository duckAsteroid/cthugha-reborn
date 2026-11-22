package io.github.duckasteroid.cthugha.params;

import io.github.duckasteroid.cthugha.params.values.DoubleParameter;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RenderModeParameterTest {

    @Test
    void dispatchFollowsTheMode() {
        RenderModeParameter mode = new RenderModeParameter("Mode", RenderMode.OVERLAY);

        assertFalse(mode.inBuffer());
        assertTrue(mode.onScreen());

        mode.setEnumeration(RenderMode.BUFFER);
        assertTrue(mode.inBuffer());
        assertFalse(mode.onScreen());

        mode.setEnumeration(RenderMode.BOTH);
        assertTrue(mode.inBuffer());
        assertTrue(mode.onScreen());
    }

    @Test
    void startsAtItsInitialMode() {
        assertEquals(RenderMode.BUFFER, new RenderModeParameter("mode", RenderMode.BUFFER).mode());
        assertEquals(RenderMode.OVERLAY, new RenderModeParameter("mode", RenderMode.OVERLAY).mode());
    }

    @Test
    void bufferOnlyAndOverlayOnlyTieVisibilityToThisParameterByName() {
        RenderModeParameter mode = new RenderModeParameter("Mode", RenderMode.BUFFER);
        DoubleParameter index = new DoubleParameter("index", 0, 1, 1);
        DoubleParameter hold = new DoubleParameter("Hold", 0, 10, 0.5);

        assertSame(index, mode.bufferOnly(index));
        assertSame(hold, mode.overlayOnly(hold));

        assertEquals("Mode", index.getUiHints().get(UiHint.VISIBLE_WHEN));
        assertEquals("BUFFER,BOTH", index.getUiHints().get(UiHint.VISIBLE_WHEN_VALUES));
        assertEquals("Mode", hold.getUiHints().get(UiHint.VISIBLE_WHEN));
        assertEquals("OVERLAY,BOTH", hold.getUiHints().get(UiHint.VISIBLE_WHEN_VALUES));
    }
}
