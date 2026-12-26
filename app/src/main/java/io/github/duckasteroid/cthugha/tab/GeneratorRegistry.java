package io.github.duckasteroid.cthugha.tab;

import io.github.duckasteroid.cthugha.params.action.AbstractAction;
import io.github.duckasteroid.cthugha.params.ParamNode;
import io.github.duckasteroid.cthugha.params.AbstractValue;
import io.github.duckasteroid.cthugha.params.Node;
import io.github.duckasteroid.cthugha.params.RestoreAware;
import io.github.duckasteroid.cthugha.params.UiHint;
import io.github.duckasteroid.cthugha.params.values.EnumParameter;
import io.github.duckasteroid.cthugha.params.values.StringParameter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;

/**
 * Manages the available {@link TabGenerator} implementations and the one currently active.
 *
 * <h2>Param tree layout</h2>
 * <pre>
 * Translate Source (this node)
 *   ├── Generator  [EnumParameter — searchable list of generator names]
 *   ├── &lt;active generator node&gt;  [the selected TabGenerator, swapped on change]
 *   ├── Presets    [AllPresetsNode — flat across all generators, if tabStore provided]
 *   ├── Save Name  [StringParameter, if tabStore provided]
 *   └── Save       [Action, if tabStore provided]
 * </pre>
 *
 * <h2>Live updates</h2>
 * <p>Two callbacks drive the rendering layer:</p>
 * <ul>
 *   <li>{@link #setOnNewGeneratorSelected} — fired when the user picks a different generator.
 *       The caller should randomise + regenerate the translation map.</li>
 *   <li>{@link #setOnRegenerateNeeded} — fired when any parameter of the current generator
 *       changes.  The caller should regenerate using the current (unchanged) params.</li>
 * </ul>
 * <p>Call {@link #beginBatch()}/{@link #endBatch()} around bulk param writes (e.g. preset load)
 * to suppress per-value regeneration triggers, and generator-selector changes during that window
 * also skip {@link #setOnNewGeneratorSelected}'s randomise-and-regenerate. Implements {@link
 * io.github.duckasteroid.cthugha.params.RestoreAware} so {@link
 * io.github.duckasteroid.cthugha.screenconfig.ScreenConfigParams#apply} gets this for free when
 * replaying a whole-tree snapshot (screen config load, or the "current" state restored on
 * startup) — see {@link #beginRestore()}/{@link #endRestore()}.</p>
 *
 * <h2>Tree change events</h2>
 * <p>{@link #setOnTreeChanged} is called whenever the active generator changes, so the caller
 * can broadcast a {@code treeChanged} SSE event and let remote clients re-fetch the param tree.</p>
 */
public class GeneratorRegistry extends ParamNode implements RestoreAware {

    private static final Logger LOG = LoggerFactory.getLogger(GeneratorRegistry.class);
    /** The main table's registry name, {@code Tab/Translate Source}. */
    public static final String MAIN_NAME = "Translate Source";
    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss");

    private final List<TabGenerator> generators;
    private final EnumParameter<String> generatorSelector;
    private TabGenerator selected;
    private int selectedIndex = 0;

    private final AllPresetsNode presetsNode;
    private final StringParameter saveName;
    private final AbstractAction saveAction;

    private Runnable onRegenerateNeeded;
    private Runnable onRestored;
    private Runnable onNewGeneratorSelected;
    private Runnable onTreeChanged;

    private final List<AbstractValue> watchedParams = new ArrayList<>();
    private volatile boolean batchMode = false;
    private boolean changingSelector = false;

    private final Runnable paramChangeHandler = () -> {
        if (!batchMode && onRegenerateNeeded != null) onRegenerateNeeded.run();
    };

    public GeneratorRegistry() {
        this(null);
    }

    public GeneratorRegistry(TabStore tabStore) {
        this(MAIN_NAME, tabStore, null);
    }

    /**
     * @param name             the node's name (and path segment)
     * @param tabStore         the shared preset library, or {@code null} for no Presets/Save
     * @param defaultGenerator simple class name of the generator selected at start, or
     *                         {@code null} for the first in alphabetical order
     */
    public GeneratorRegistry(String name, TabStore tabStore, String defaultGenerator) {
        super(name);
        withUiHint(UiHint.ICON, "layers");

        generators = StreamSupport
                .stream(ServiceLoader.load(TabGenerator.class).spliterator(), false)
                .sorted(Comparator.comparing(g -> g.getClass().getSimpleName()))
                .collect(Collectors.toList());

        List<String> names = generators.stream()
                .map(g -> g.getClass().getSimpleName())
                .collect(Collectors.toList());
        if (defaultGenerator != null) {
            for (int i = 0; i < generators.size(); i++) {
                if (names.get(i).equals(defaultGenerator)) {
                    selectedIndex = i;
                }
            }
        }
        generatorSelector = new EnumParameter<>("Generator", names, names.get(selectedIndex));
        generatorSelector.withUiHint(UiHint.CONTROL_TYPE, UiHint.LIST);
        generatorSelector.withUiHint(UiHint.ICON, "cpu");
        generatorSelector.withDescription("Selects which translation-table generator (Spiral, "
            + "Hurricane, Smoke, etc.) computes the pixel displacement map. Switching swaps in "
            + "that generator's own parameters and regenerates the map.");
        generatorSelector.withNoAnimate();

        // A change to any generator value regenerates the whole translation table off the GL
        // thread, so a per-tick continuous binding would keep a core regenerating for as long as
        // it runs. Edge-triggered bindings can still set these values one-off.
        List<AbstractValue> generatorValues = new ArrayList<>();
        generators.forEach(g -> collectValues(g, generatorValues));
        generatorValues.forEach(AbstractValue::withNoAnimate);

        selected = generators.get(selectedIndex);

        if (tabStore != null) {
            presetsNode = new AllPresetsNode(tabStore, generators, this);
            presetsNode.setOnRefreshed(() -> {
                if (onTreeChanged != null) onTreeChanged.run();
            });
            saveName = new StringParameter("Save Name", "");
            saveName.withNoPersist();
            saveName.withDescription("Name to save the current generator's parameters under. "
                + "If left blank, a name is generated from the generator and a timestamp.");
            saveAction = buildSaveAction(tabStore);
        } else {
            presetsNode = null;
            saveName = null;
            saveAction = null;
        }

        generatorSelector.addChangeListener(() -> {
            if (changingSelector) return;
            // While batchMode is on (e.g. a whole-tree snapshot restore in progress — see
            // RestoreAware), a selector change must still swap in the right generator node, but
            // must not fire onNewGeneratorSelected: that callback randomises the generator's
            // params, which would clobber the values the same snapshot is about to apply.
            applySelection(generatorSelector.getValue().intValue(), !batchMode);
        });

        rebuildChildren();
        watchParamChanges(selected);
    }

    // -------------------------------------------------------------------------
    // Public API
    // -------------------------------------------------------------------------

    public void setOnRegenerateNeeded(Runnable r)    { this.onRegenerateNeeded = r; }
    public void setOnNewGeneratorSelected(Runnable r) { this.onNewGeneratorSelected = r; }
    public void setOnTreeChanged(Runnable r)          { this.onTreeChanged = r; }
    /** Fired by {@link #endRestore()} instead of {@link #setOnRegenerateNeeded}'s callback, if set. */
    public void setOnRestored(Runnable r)             { this.onRestored = r; }

    /**
     * Suppresses per-parameter regeneration callbacks during bulk param writes.
     * Always pair with {@link #endBatch()}.
     */
    public void beginBatch() { batchMode = true; }

    /** Re-enables per-parameter regeneration callbacks. */
    public void endBatch()   { batchMode = false; }

    /** {@link RestoreAware}: equivalent to {@link #beginBatch()}. */
    @Override public void beginRestore() { beginBatch(); }

    /**
     * {@link RestoreAware}: re-enables regeneration callbacks, then explicitly triggers one
     * regeneration using the just-restored generator/params (no randomisation) so the translation
     * map reflects them — nothing else would, since {@link #beginRestore()} suppressed every
     * per-value trigger that normally does this.
     */
    @Override public void endRestore() {
        endBatch();
        Runnable callback = onRestored != null ? onRestored : onRegenerateNeeded;
        if (callback != null) callback.run();
    }

    /** Generates a translation map using the current generator after randomising its params. */
    public TabMapping generate(int width, int height, Random rng) {
        beginBatch();
        selected.randomise(rng);
        endBatch();
        return selected.generate(width, height, rng);
    }

    /** Generates a translation map using the current generator's current param values (no randomise). */
    public TabMapping generateCurrent(int width, int height, Random rng) {
        return selected.generate(width, height, rng);
    }

    /**
     * Requests that the current generator's params be randomised and the map regenerated, via
     * the same {@link #setOnNewGeneratorSelected} callback a generator pick fires.
     */
    public void requestRandomise() {
        if (onNewGeneratorSelected != null) onNewGeneratorSelected.run();
    }

    /** Picks a random generator and fires {@link #setOnNewGeneratorSelected}. */
    public void selectRandom(Random rng) {
        applySelection(rng.nextInt(generators.size()), true);
    }

    /** Steps to the next (+1) or previous (-1) generator and fires {@link #setOnNewGeneratorSelected}. */
    public void stepSelection(int delta) {
        int n = generators.size();
        applySelection(Math.floorMod(selectedIndex + delta, n), true);
    }

    /**
     * Selects the generator whose simple class name matches {@code simpleName}, without
     * triggering a regeneration. Used when restoring a saved preset (the caller supplies
     * the pre-built buffer).
     */
    public void selectBySimpleName(String simpleName) {
        for (int i = 0; i < generators.size(); i++) {
            if (generators.get(i).getClass().getSimpleName().equals(simpleName)) {
                applySelection(i, false);
                return;
            }
        }
        throw new IllegalArgumentException("No TabGenerator with simple name: " + simpleName);
    }

    public String getLastGenerated() {
        return selected != null ? selected.getClass().getSimpleName() : "";
    }

    public List<TabGenerator> getSources() {
        return Collections.unmodifiableList(generators);
    }

    public TabGenerator getSelected() {
        return selected;
    }

    // -------------------------------------------------------------------------
    // Internal
    // -------------------------------------------------------------------------

    /**
     * Core selection change: updates {@link #selected}, rebuilds tree children, syncs the
     * {@link #generatorSelector} param, and optionally fires the regeneration callback.
     */
    private void applySelection(int idx, boolean triggerRegenerate) {
        TabGenerator next = generators.get(idx);
        boolean changed = (next != selected);
        TabGenerator previous = selected;

        selected = next;
        selectedIndex = idx;

        // Sync selector param without re-entering this method
        changingSelector = true;
        generatorSelector.setValue(idx);
        changingSelector = false;

        if (changed) {
            watchParamChanges(selected);
            // Swap only the generator node in place, rather than wiping and rebuilding the whole
            // child list — ActionTreeBuilder attaches extra actions (Randomise, Next, Previous,
            // etc.) onto this node after construction, and a full rebuild would silently drop them.
            replaceChild(previous, selected);
            if (onTreeChanged != null) onTreeChanged.run();
        }

        if (triggerRegenerate && onNewGeneratorSelected != null) {
            onNewGeneratorSelected.run();
        }
    }

    private void rebuildChildren() {
        addChild(generatorSelector);
        addChild(selected);
        if (presetsNode != null) addChild(presetsNode);
        if (saveName != null) addChild(saveName);
        if (saveAction != null) addChild(saveAction);
    }

    private void watchParamChanges(TabGenerator gen) {
        watchedParams.forEach(p -> p.removeChangeListener(paramChangeHandler));
        watchedParams.clear();
        collectValues(gen, watchedParams);
        watchedParams.forEach(p -> p.addChangeListener(paramChangeHandler));
    }

    private void collectValues(Node node, List<AbstractValue> result) {
        if (node instanceof AbstractValue av) {
            result.add(av);
        } else {
            node.getChildren().forEach(child -> collectValues(child, result));
        }
    }

    private AbstractAction buildSaveAction(TabStore tabStore) {
        AbstractAction save = new AbstractAction("Save", ctx -> {
            if (ctx instanceof TabActionContext tctx) {
                TabGenerator sel = getSelected();
                if (sel == null) { tctx.notify("no translation active"); return; }
                String typed = saveName.getValue().trim();
                String name = typed.isEmpty()
                        ? sel.getClass().getSimpleName() + "_" + LocalDateTime.now().format(TIMESTAMP)
                        : typed;
                try {
                    tabStore.save(sel, name, tctx.tableFor(this).currentBuffer(), tctx.resolution());
                    saveName.setValue("");
                    tctx.notify("saved: " + name);
                } catch (IOException e) {
                    LOG.error("Failed to save translation preset", e);
                    tctx.notify("save failed");
                }
            }
        });
        save.withUiHint(UiHint.ICON, "save");
        save.withDescription("Saves the active generator's current parameters and translation "
            + "buffer as a named preset under Save Name (or an auto-generated name).");
        return save;
    }
}
