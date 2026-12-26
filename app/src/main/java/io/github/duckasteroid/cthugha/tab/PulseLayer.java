package io.github.duckasteroid.cthugha.tab;

import io.github.duckasteroid.cthugha.params.ParamNode;
import io.github.duckasteroid.cthugha.params.UiHint;
import io.github.duckasteroid.cthugha.params.values.DoubleParameter;

/**
 * The pulse layer: a second translation table whose displacement the translate pass adds on top
 * of the main table's (after the A/B morph), weighted by {@link #amount}. Mounted as
 * {@code Tab/Translate Source/Pulse}.
 *
 * <p>At {@code Amount} 0 (the default) the translate output is exactly the main table's. Its
 * table comes from its own {@link GeneratorRegistry}, {@link #source} ({@code …/Pulse/Source}),
 * which starts on {@code NoDistortion} (zero displacement) and shares the {@code tabs/} preset
 * library with the main table; {@link #table} holds its CPU-side buffers.</p>
 *
 * <h2>Swapping in a new table</h2>
 * <p>The GPU side keeps two textures, the live table and a spare. A new table is uploaded into
 * the spare and goes live at the next quiet moment: once {@code Amount} is at or below
 * {@link #SWAP_AMOUNT}, or {@link #SWAP_TIMEOUT_SECONDS} after it arrived. A table that arrives
 * while another is waiting replaces it, keeping the first one's arrival time, so a slider drag
 * lands as one swap.</p>
 */
public class PulseLayer extends ParamNode {

    /** An {@code Amount} at or below this lets a new table go live without a visible jump. */
    static final double SWAP_AMOUNT = TableMorph.SWAP_VISIBILITY;
    /** How long a new table waits for a quiet moment before going live anyway. */
    static final double SWAP_TIMEOUT_SECONDS = TableMorph.DEFAULT_OWNED_SWAP_TIMEOUT_SECONDS;

    /** The pulse registry's node name. */
    public static final String SOURCE_NAME = "Source";
    /** The generator a fresh pulse layer starts on. */
    static final String DEFAULT_GENERATOR = "NoDistortion";

    /** GL-side operations on the two pulse textures. */
    public interface Slots {
        /** Uploads {@code table} into the spare texture. */
        void uploadSpare(TabBuffer table);

        /** Makes the spare texture live; the previously live one becomes the spare. */
        void promoteSpare();
    }

    /** Weight of the pulse table's displacement in the translate pass, 0–1. */
    public final DoubleParameter amount = new DoubleParameter("Amount", 0.0, 1.0, 0.0);
    /** Where the pulse table comes from. */
    public final GeneratorRegistry source;
    /** The pulse table's CPU-side buffers. */
    public final TranslationTable table;

    private Slots slots;
    private boolean pending;
    private long pendingSinceNanos;

    public PulseLayer(TabStore tabStore) {
        super("Pulse");
        withUiHint(UiHint.ICON, "activity");
        withDescription("A second translation table laid over the main one: its displacement is "
            + "added on top, weighted by Amount. Bind Amount to the beat or the music (e.g. "
            + "beatPulse(), music.bassLevel()) to make the flow pulse in time. At Amount 0 the "
            + "main table is unchanged.");
        amount.withDescription("How much of the pulse table's displacement is added to the main "
            + "table's: 0 is off, 1 adds all of it. Animate it to drive the pulse from the music.");
        source = new GeneratorRegistry(SOURCE_NAME, tabStore, DEFAULT_GENERATOR);
        source.withDescription("The generator (or saved preset) whose table the pulse adds. "
            + "Small, local flows suit it best, e.g. a gentle zoom or a slow Spiral.");
        table = new TranslationTable(source);
        addChild(amount);
        addChild(source);
    }

    /** Attaches the GL-side textures. */
    public void setSlots(Slots slots) {
        this.slots = slots;
    }

    /** Makes {@code t} live at once (start-up, a restored config, a resize). GL thread. */
    public void fill(TabBuffer t) {
        slots.uploadSpare(t);
        slots.promoteSpare();
        pending = false;
    }

    /** A new pulse table: uploads it into the spare to go live at the next quiet moment. GL thread. */
    public void onNewTable(TabBuffer t, long nowNanos) {
        slots.uploadSpare(t);
        if (!pending) pendingSinceNanos = nowNanos;
        pending = true;
        frame(nowNanos);
    }

    /** Lands a waiting table if the moment is quiet enough. Once per frame, GL thread. */
    public void frame(long nowNanos) {
        if (!pending) return;
        if (amount.value <= SWAP_AMOUNT
                || nowNanos - pendingSinceNanos >= (long) (SWAP_TIMEOUT_SECONDS * 1e9)) {
            slots.promoteSpare();
            pending = false;
        }
    }

    /** Whether a new table is waiting in the spare. */
    boolean isPending() {
        return pending;
    }
}
