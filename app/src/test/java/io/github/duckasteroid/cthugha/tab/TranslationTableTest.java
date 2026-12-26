package io.github.duckasteroid.cthugha.tab;

import org.junit.jupiter.api.Test;

import java.awt.Dimension;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TranslationTableTest {

    private final Random rng = new Random(1);

    private TranslationTable smallTable() {
        TranslationTable table = new TranslationTable(new GeneratorRegistry());
        table.init(new Dimension(8, 4), rng);
        return table;
    }

    @Test
    void adoptedTablesReuseTheReplacedBuffer() {
        TranslationTable table = smallTable();
        TabBuffer original = table.buffer();

        TranslationTable.Computed first = table.compute(false, rng);
        assertTrue(table.adopt(first));
        assertSame(first.buffer(), table.buffer());

        TranslationTable.Computed second = table.compute(false, rng);
        assertSame(original, second.buffer(), "the buffer replaced by the last adoption is reused");
        assertTrue(table.adopt(second));
        assertSame(first.buffer(), table.compute(false, rng).buffer());
    }

    @Test
    void tableComputedBeforeAPresetLoadIsDiscarded() {
        TranslationTable table = smallTable();
        TranslationTable.Computed stale = table.compute(false, rng);
        TabBuffer preset = new TabBuffer(new Dimension(8, 4));
        table.load(preset);

        assertFalse(table.adopt(stale));
        assertSame(preset, table.buffer());
    }

    @Test
    void tableComputedBeforeAResizeIsDiscarded() {
        TranslationTable table = smallTable();
        TranslationTable.Computed stale = table.compute(false, rng);
        TabBuffer identity = table.resize(new Dimension(4, 2));

        assertFalse(table.adopt(stale));
        assertSame(identity, table.buffer());
        TabBuffer next = table.compute(false, rng).buffer();
        assertTrue(next.width == 4 && next.height == 2, "computes at the new size");
    }
}
