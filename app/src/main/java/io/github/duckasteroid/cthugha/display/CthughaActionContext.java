package io.github.duckasteroid.cthugha.display;

import com.asteroid.duck.opengl.util.renderaction.RenderActionQueue;
import io.github.duckasteroid.cthugha.JCthugha;
import io.github.duckasteroid.cthugha.map.PaletteActionContext;
import io.github.duckasteroid.cthugha.map.PaletteMap;
import io.github.duckasteroid.cthugha.tab.*;

import java.awt.Dimension;
import java.util.Random;

/**
 * Concrete {@link TabActionContext} backed by a live {@link JCthugha} instance.
 * Created once in {@link CthughaWindow#init()} and shared with the remote server
 * so that both keyboard bindings and remote API calls execute actions in the same context.
 */
public class CthughaActionContext implements TabActionContext, PaletteActionContext {

    private final JCthugha cthugha;
    private final Random rng;
    private final RenderActionQueue renderActions;
    private final TableTarget mainTarget;
    private final TableTarget pulseTarget;

    /**
     * @param rebuildTranslateMap GL thread: lands the main table's new buffer (morphs to it)
     * @param rebuildPulseMap     GL thread: lands the pulse table's new buffer
     */
    public CthughaActionContext(JCthugha cthugha, Random rng, RenderActionQueue renderActions,
                                 Runnable rebuildTranslateMap, Runnable rebuildPulseMap) {
        this.cthugha = cthugha;
        this.rng = rng;
        this.renderActions = renderActions;
        this.mainTarget = target(cthugha.mainTable, "rebuildTranslateMap", rebuildTranslateMap);
        this.pulseTarget = target(cthugha.pulse.table, "rebuildPulseMap", rebuildPulseMap);
    }

    private TableTarget target(TranslationTable table, String actionName, Runnable rebuild) {
        return new TableTarget() {
            @Override public TabBuffer currentBuffer() { return table.buffer(); }
            @Override public void load(TabBuffer buf) {
                table.load(buf);
                renderActions.enqueue(actionName, rc -> rebuild.run());
            }
        };
    }

    @Override public TabStore tabStore()          { return cthugha.tabStore; }
    @Override public TableTarget tableFor(GeneratorRegistry registry) {
        return registry == cthugha.pulse.source ? pulseTarget : mainTarget;
    }
    @Override public Dimension resolution()       { return new Dimension(cthugha.bufferWidth, cthugha.bufferHeight); }
    @Override public Random rng()                 { return rng; }
    @Override public void notify(String message)  { cthugha.notify(message); }
    @Override public PaletteMap currentPalette()       { return cthugha.paletteMap; }
    @Override public void loadPalette(PaletteMap map)  { cthugha.loadPalette(map); }
}
