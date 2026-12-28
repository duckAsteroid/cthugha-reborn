package io.github.duckasteroid.cthugha.screenconfig;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.github.duckasteroid.cthugha.params.action.Invoker;
import io.github.duckasteroid.cthugha.params.DynamicChildList.ChildSpec;

import java.util.List;
import java.util.Map;

/**
 * Persistent named snapshot of the whole parameter tree (waves, bindings, active palette,
 * active tab generator and its params, blur, etc.) captured via {@link ScreenConfigParams}.
 *
 * <p>Serialised as {@code <slug>.json} inside the screen-configs directory. Unlike a saved tab
 * preset, no resolution-bound binary is stored alongside it: the active tab generator's own
 * params are captured like any other value and its translation map is regenerated on load at
 * whatever resolution is current, so a screen config is resolution-independent by construction.</p>
 */
public class ScreenConfig {
    public String name;
    /** Flat, order-preserving path→value map; paths are slash-delimited relative to the tree root. */
    public Map<String, Object> params;

    /**
     * Recreation specs for opted-in {@code DynamicChildList} subtrees (e.g. "Bindings"), keyed by
     * subtree path. {@code null} on configs saved before this field existed — {@link
     * ScreenConfigStore#load} treats that the same as an empty map, simply skipping dynamic-child
     * recreation for such older files.
     */
    public Map<String, List<ChildSpec>> dynamicChildren;

    /**
     * SHA-256 hash of the parameter tree's shape at save time — see {@link
     * ScreenConfigParams#structureHash}. {@code null} on configs saved before this field existed;
     * {@link ScreenConfigParams#apply} treats that the same as a hash that simply hasn't been
     * checked, skipping the structure-change warning rather than reporting a false mismatch.
     */
    public String structureHash;

    /** When and by whom a config was saved: {@code at} is an ISO-8601 instant, {@code by} the {@link Invoker} of the Save action. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Attribution(String at, Invoker by) {}

    /**
     * Who first saved this config; kept across overwrites. Null on configs saved before
     * attribution existed (an overwrite leaves it null rather than guessing) and always on the
     * auto-saved current state, so neither writes the field.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public Attribution created;

    /** Who saved this config last; null as for {@link #created}. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public Attribution saved;

    /** Free text describing the config, a paragraph or more, written by whoever saved it; null if none. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public String notes;

    /** File name within the store directory — set by {@link ScreenConfigStore} on load, never serialised. */
    @JsonIgnore
    public String fileName;
}
