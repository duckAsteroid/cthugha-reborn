package io.github.duckasteroid.cthugha.tab;

import io.github.duckasteroid.cthugha.params.action.AbstractAction;
import io.github.duckasteroid.cthugha.params.ParamNode;
import io.github.duckasteroid.cthugha.params.UiHint;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;

/**
 * A container node representing one saved translation preset.
 *
 * <p>Named after the preset's display name, with two {@link AbstractAction} children:</p>
 * <ul>
 *   <li><b>Load</b> — applies the config's params to the canonical generator, loads (or
 *       regenerates) the {@code .tab} binary, and replaces the active buffer.</li>
 *   <li><b>Delete</b> — removes the preset folder from disk; every Presets list refreshes
 *       through {@link TabStore#addChangeListener}.</li>
 * </ul>
 *
 * <p>Load targets the {@link GeneratorRegistry} the preset is listed under, and the table that
 * registry computes ({@link TabActionContext#tableFor}).</p>
 */
public class TabConfigNode extends ParamNode {

    private static final Logger LOG = LoggerFactory.getLogger(TabConfigNode.class);

    public TabConfigNode(TabConfig config, TabGenerator generator, GeneratorRegistry registry) {
        super(config.name);

        AbstractAction load = new AbstractAction("Load", ctx -> {
            if (ctx instanceof TabActionContext tctx) {
                try {
                    registry.beginBatch();
                    TabBuffer buf = tctx.tabStore().load(config, generator, tctx.resolution(), tctx.rng());
                    registry.endBatch();
                    registry.selectBySimpleName(generator.getClass().getSimpleName());
                    tctx.tableFor(registry).load(buf);
                    tctx.notify("Loaded: " + config.name);
                } catch (IOException e) {
                    registry.endBatch();
                    LOG.error("Failed to load preset '{}'", config.name, e);
                    tctx.notify("Load failed: " + config.name);
                }
            }
        });
        load.withUiHint(UiHint.ICON, "folder-open");
        load.withDescription("Applies this preset's saved parameters to the generator and "
            + "loads (or regenerates) its translation map, replacing the active buffer.");
        addChild(load);

        AbstractAction delete = new AbstractAction("Delete", ctx -> {
            if (ctx instanceof TabActionContext tctx) {
                try {
                    tctx.tabStore().delete(config, generator);
                    tctx.notify("Deleted: " + config.name);
                } catch (IOException e) {
                    LOG.error("Failed to delete preset '{}'", config.name, e);
                    tctx.notify("Delete failed: " + config.name);
                }
            }
        });
        delete.withUiHint(UiHint.ICON, "trash-2");
        delete.withDescription("Permanently removes this saved preset from disk.");
        addChild(delete);
    }
}
