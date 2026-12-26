package io.github.duckasteroid.cthugha.tab;

import io.github.duckasteroid.cthugha.params.action.ActionContext;

import java.awt.Dimension;

/**
 * Extended {@link ActionContext} that exposes the tab-persistence aspects of the
 * running application.  Actions defined in the {@code tab} package cast to this
 * interface to access the store and the translation tables.
 */
public interface TabActionContext extends ActionContext {
    /** The persistent store for reading and writing saved tab presets. */
    TabStore tabStore();

    /**
     * The table computed by {@code registry}: the main table for the main registry, the pulse
     * table for the pulse layer's. Preset Load and Save act on the table of the registry they
     * belong to.
     */
    TableTarget tableFor(GeneratorRegistry registry);

    /** The render resolution (determines {@code .tab} filename on save/load). */
    Dimension resolution();

    /** One translation table, as seen by the preset actions. */
    interface TableTarget {
        /** The buffer in use. */
        TabBuffer currentBuffer();

        /**
         * Replaces the table with {@code buf} on the CPU side and queues it for the GPU on the
         * render thread, where it lands as that table normally takes a new one (the main table
         * morphs to it; the pulse table swaps at its next quiet moment).
         */
        void load(TabBuffer buf);
    }
}
