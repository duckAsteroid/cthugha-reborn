package io.github.duckasteroid.cthugha.tab;

import io.github.duckasteroid.cthugha.params.Node;
import io.github.duckasteroid.cthugha.params.action.Action;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.awt.Dimension;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Preset Save and Load act on the table of the registry they belong to. */
class PresetTargetTest {

    private static final Dimension SIZE = new Dimension(6, 4);

    /** A table target that records what was loaded into it. */
    private static final class FakeTarget implements TabActionContext.TableTarget {
        final TranslationTable table;
        final List<TabBuffer> loaded = new ArrayList<>();
        FakeTarget(TranslationTable table) { this.table = table; }
        @Override public TabBuffer currentBuffer() { return table.buffer(); }
        @Override public void load(TabBuffer buf) { table.load(buf); loaded.add(buf); }
    }

    @TempDir Path tabs;
    private TabStore store;
    private GeneratorRegistry main;
    private PulseLayer pulse;
    private FakeTarget mainTarget;
    private FakeTarget pulseTarget;
    private TabActionContext ctx;
    private final Random rng = new Random(3);

    @BeforeEach
    void setUp() {
        store = new TabStore(tabs);
        main = new GeneratorRegistry(store);
        pulse = new PulseLayer(store);
        TranslationTable mainTable = new TranslationTable(main);
        mainTable.init(SIZE, rng);
        pulse.table.init(SIZE, rng);
        mainTarget = new FakeTarget(mainTable);
        pulseTarget = new FakeTarget(pulse.table);
        ctx = new TabActionContext() {
            @Override public TabStore tabStore() { return store; }
            @Override public TableTarget tableFor(GeneratorRegistry r) {
                return r == pulse.source ? pulseTarget : mainTarget;
            }
            @Override public Dimension resolution() { return SIZE; }
            @Override public void notify(String message) {}
            @Override public Random rng() { return rng; }
        };
    }

    @Test
    void aPresetSavedFromThePulseAppearsInBothListsAndLoadsIntoEachOwnTable() {
        pulse.source.selectBySimpleName("Spiral");
        pulse.source.getChild("Save Name").map(n -> (io.github.duckasteroid.cthugha.params.values.StringParameter) n)
                .orElseThrow().setValue("pulse spiral");
        action(pulse.source, "Save").execute(ctx);

        Node inMain = node(main, "Presets", "Spiral", "pulse spiral");
        Node inPulse = node(pulse.source, "Presets", "Spiral", "pulse spiral");

        action(inPulse, "Load").execute(ctx);
        assertEquals(1, pulseTarget.loaded.size());
        assertTrue(mainTarget.loaded.isEmpty(), "loading from the pulse leaves the main table alone");
        assertSame(pulseTarget.loaded.get(0), pulse.table.buffer());

        action(inMain, "Load").execute(ctx);
        assertEquals(1, mainTarget.loaded.size());
        assertEquals("Spiral", main.getLastGenerated());
    }

    @Test
    void aPresetDeletedFromOneListLeavesBoth() {
        main.selectBySimpleName("Ripple");
        action(main, "Save").execute(ctx);
        Node group = node(pulse.source, "Presets", "Ripple");
        Node preset = group.getChildren().findFirst().orElseThrow();

        action(preset, "Delete").execute(ctx);

        assertTrue(main.getChild("Presets").orElseThrow().getChild("Ripple").isEmpty());
        assertTrue(pulse.source.getChild("Presets").orElseThrow().getChild("Ripple").isEmpty());
    }

    @Test
    void aStoreChangeFiresTreeChangedOnEveryRegistry() {
        int[] fired = {0, 0};
        main.setOnTreeChanged(() -> fired[0]++);
        pulse.source.setOnTreeChanged(() -> fired[1]++);
        action(main, "Save").execute(ctx);
        assertEquals(1, fired[0]);
        assertEquals(1, fired[1]);
    }

    private static Action action(Node parent, String name) {
        return (Action) parent.getChild(name).orElseThrow(() -> new AssertionError("no " + name));
    }

    private static Node node(Node root, String... path) {
        Node n = root;
        for (String p : path) {
            final Node parent = n;
            n = parent.getChild(p).orElseThrow(() -> new AssertionError("no " + p + " under " + parent.getName()));
        }
        return n;
    }
}
