package io.github.duckasteroid.cthugha.tab;

import java.awt.Dimension;
import java.util.Random;

/**
 * The CPU side of one translation table: the {@link TabBuffer} in use, a spare buffer the next
 * regeneration computes into, and the {@link GeneratorRegistry} that computes it.
 *
 * <p>Regeneration runs off the GL thread ({@link #compute}) and the result is adopted on the GL
 * thread ({@link #adopt}). A table replaced from outside in the meantime (a preset load, a
 * resize) bumps an epoch, so a computation that started before it is discarded on arrival
 * rather than overwriting the newer table.</p>
 */
public class TranslationTable {

    /** A table computed off the GL thread, tagged with the epoch it was computed against. */
    public record Computed(TabBuffer buffer, long epoch) {}

    private final GeneratorRegistry registry;

    private TabBuffer buffer;
    /** A buffer no longer in use, reused by the next {@link #compute}; guarded by this. */
    private TabBuffer spare;
    /** Bumped whenever the table is replaced from outside {@link #adopt}; guarded by this. */
    private long epoch;
    private int width;
    private int height;

    public TranslationTable(GeneratorRegistry registry) {
        this.registry = registry;
    }

    /** The registry whose generator computes this table. */
    public GeneratorRegistry registry() {
        return registry;
    }

    /**
     * Sizes the table and fills it from the registry's current generator with its current
     * parameter values (no randomising), so a fresh session starts from a reproducible table.
     */
    public synchronized void init(Dimension size, Random rng) {
        width = size.width;
        height = size.height;
        buffer = new TabBuffer(size);
        buffer.fill(registry.generateCurrent(width, height, rng), rng);
        spare = null;
    }

    /** The buffer in use. */
    public synchronized TabBuffer buffer() {
        return buffer;
    }

    /**
     * Replaces the buffer with one built elsewhere (e.g. a saved preset). A computation that
     * started before this call is discarded when it arrives.
     */
    public synchronized void load(TabBuffer t) {
        epoch++;
        retire(buffer);
        buffer = t;
    }

    /**
     * Changes the size and replaces the table with an identity table at that size (each pixel
     * reads itself), until it is regenerated. A computation at the old size is discarded.
     *
     * @return the identity table now in use
     */
    public synchronized TabBuffer resize(Dimension size) {
        width = size.width;
        height = size.height;
        TabBuffer identity = TabBuffer.identity(size);
        load(identity);
        spare = null; // the old-size buffer load() kept is no use at the new size
        return identity;
    }

    /**
     * Computes the table into the spare buffer (safe off the GL thread). With {@code randomise}
     * the generator's parameters are randomised first.
     */
    public Computed compute(boolean randomise, Random rng) {
        TabBuffer buf;
        long e;
        int w;
        int h;
        synchronized (this) {
            w = width;
            h = height;
            buf = (spare != null && spare.width == w && spare.height == h)
                    ? spare : new TabBuffer(new Dimension(w, h));
            spare = null;
            e = epoch;
        }
        buf.fill(randomise
                ? registry.generate(w, h, rng)
                : registry.generateCurrent(w, h, rng), rng);
        return new Computed(buf, e);
    }

    /**
     * Makes a computed table the one in use, keeping the previous buffer as the spare. GL
     * thread only.
     *
     * @return {@code false} if the table was replaced after the computation started, in which
     *         case the result is discarded
     */
    public synchronized boolean adopt(Computed computed) {
        if (computed.epoch() != epoch) {
            retire(computed.buffer());
            return false;
        }
        retire(buffer);
        buffer = computed.buffer();
        return true;
    }

    /** Keeps {@code buf} as the spare if there isn't one yet. Callers hold this object's lock. */
    private void retire(TabBuffer buf) {
        if (spare == null && buf != null) spare = buf;
    }
}
