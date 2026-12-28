package io.github.duckasteroid.cthugha.display.phase;

/** What a quote's transform turns and scales about, and what sits centred on screen. */
public enum QuotePivot {
    /** The quote and its attribution together, as one block. */
    BLOCK,
    /** The quote line alone; the attribution swings round it. */
    QUOTE
}
