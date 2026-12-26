package io.github.duckasteroid.cthugha.tab;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.awt.Dimension;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PulseLayerTest {

    private static final long MS = 1_000_000L;

    /** Tracks what the two pulse textures hold, as the GL side would. */
    private static final class FakeSlots implements PulseLayer.Slots {
        final Object[] tex = new Object[2];
        int live = 0;
        final List<String> ops = new ArrayList<>();

        @Override public void uploadSpare(TabBuffer table) { tex[1 - live] = table; ops.add("upload"); }
        @Override public void promoteSpare() { live = 1 - live; ops.add("promote"); }
        Object live() { return tex[live]; }
    }

    @TempDir Path tabs;
    private PulseLayer pulse;
    private FakeSlots slots;
    private final TabBuffer t0 = table(), t1 = table(), t2 = table();

    private static TabBuffer table() { return new TabBuffer(new Dimension(2, 2)); }

    @BeforeEach
    void setUp() {
        pulse = new PulseLayer(new TabStore(tabs));
        slots = new FakeSlots();
        pulse.setSlots(slots);
        pulse.fill(t0);
        slots.ops.clear();
    }

    @Test
    void startsOffOnNoDistortion() {
        assertEquals(0.0, pulse.amount.value);
        assertEquals("NoDistortion", pulse.source.getLastGenerated());
        assertEquals("Source", pulse.source.getName());
        assertTrue(pulse.amount.isAnimatable());
    }

    @Test
    void freshPulseTableHasNoDisplacement() {
        pulse.table.init(new Dimension(5, 3), new Random(1));
        TabBuffer identity = TabBuffer.identity(new Dimension(5, 3));
        assertEquals(identity.getBuffer(), pulse.table.buffer().getBuffer());
    }

    @Test
    void fillMakesTheTableLiveAtOnce() {
        assertSame(t0, slots.live());
        assertFalse(pulse.isPending());
    }

    @Test
    void newTableGoesLiveAtOnceWhileAmountIsQuiet() {
        pulse.amount.setValue(0.05);
        pulse.onNewTable(t1, 0);
        assertSame(t1, slots.live());
        assertFalse(pulse.isPending());
    }

    @Test
    void newTableWaitsForAQuietMomentWhileAmountIsHigh() {
        pulse.amount.setValue(0.8);
        pulse.onNewTable(t1, 0);
        assertSame(t0, slots.live());
        assertTrue(pulse.isPending());

        pulse.frame(100 * MS);
        assertSame(t0, slots.live(), "still loud: keeps waiting");

        pulse.amount.setValue(0.02);
        pulse.frame(200 * MS);
        assertSame(t1, slots.live(), "lands in the trough");
    }

    @Test
    void newTableLandsAfterTheTimeoutIfAmountStaysHigh() {
        pulse.amount.setValue(1.0);
        pulse.onNewTable(t1, 0);
        pulse.frame(999 * MS);
        assertSame(t0, slots.live());
        pulse.frame(1000 * MS);
        assertSame(t1, slots.live());
    }

    @Test
    void aTableArrivingWhileAnotherWaitsReplacesItAndKeepsTheFirstArrivalTime() {
        pulse.amount.setValue(1.0);
        pulse.onNewTable(t1, 0);
        pulse.onNewTable(t2, 600 * MS);
        pulse.frame(1000 * MS);
        assertSame(t2, slots.live(), "one swap, to the latest table, timed from the first");
        assertEquals(1, slots.ops.stream().filter("promote"::equals).count());
    }
}
