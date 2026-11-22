package io.github.duckasteroid.cthugha.params;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class IndexRangeTest {

    @Test
    void defaultFullRangeKeepsLumaAsTheIndex() {
        IndexRange range = new IndexRange();
        for (double luma : new double[] {0.0, 0.3, 1.0}) {
            assertEquals(luma, IndexRange.remap(range.low.value, range.high.value, luma), 1e-12);
        }
    }

    @Test
    void mapsLumaOntoTheRange() {
        assertEquals(0.75, IndexRange.remap(0.75, 1.0, 0.0), 1e-12);
        assertEquals(0.875, IndexRange.remap(0.75, 1.0, 0.5), 1e-12);
        assertEquals(1.0, IndexRange.remap(0.75, 1.0, 1.0), 1e-12);
    }

    @Test
    void lowEqualToHighGivesASingleEntry() {
        assertEquals(0.4, IndexRange.remap(0.4, 0.4, 0.0), 1e-12);
        assertEquals(0.4, IndexRange.remap(0.4, 0.4, 1.0), 1e-12);
    }

    @Test
    void lowAboveHighReversesTheMapping() {
        assertEquals(1.0, IndexRange.remap(1.0, 0.0, 0.0), 1e-12);
        assertEquals(0.0, IndexRange.remap(1.0, 0.0, 1.0), 1e-12);
    }

    @Test
    void addToAddsBothDialsShownOnlyInTheBuffer() {
        ContainerNode parent = new ContainerNode("Quotes");
        RenderModeParameter mode = new RenderModeParameter("Mode", RenderMode.OVERLAY);
        parent.addChild(mode);
        IndexRange range = new IndexRange();

        range.addTo(parent, mode);

        assertEquals(List.of("Mode", "Index Low", "Index High"),
                parent.getChildren().map(Node::getName).toList());
        assertEquals("BUFFER,BOTH", range.low.getUiHints().get(UiHint.VISIBLE_WHEN_VALUES));
        assertEquals("BUFFER,BOTH", range.high.getUiHints().get(UiHint.VISIBLE_WHEN_VALUES));
    }
}
