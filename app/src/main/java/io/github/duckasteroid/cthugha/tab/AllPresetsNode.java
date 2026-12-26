package io.github.duckasteroid.cthugha.tab;

import io.github.duckasteroid.cthugha.params.ParamNode;
import io.github.duckasteroid.cthugha.params.ContainerNode;
import io.github.duckasteroid.cthugha.params.Node;
import io.github.duckasteroid.cthugha.params.UiHint;

import java.util.List;
import java.util.stream.Collectors;

/**
 * A presets browser that lists saved tabs for every generator in one place.
 *
 * <p>Mounted at the registry root so presets are accessible without navigating into a specific
 * generator. Generators with no saved presets are omitted. Each generator that has presets
 * appears as a sub-container named by its simple class name.</p>
 *
 * <p>It refreshes itself after every save or delete in the {@link TabStore}, whichever
 * registry made it, and then runs the {@link #setOnRefreshed} callback. Each preset's Load
 * targets the registry this node belongs to.</p>
 */
public class AllPresetsNode extends ParamNode {

    private final TabStore store;
    private final List<TabGenerator> generators;
    private final GeneratorRegistry registry;
    private volatile Runnable onRefreshed = () -> {};

    public AllPresetsNode(TabStore store, List<TabGenerator> generators, GeneratorRegistry registry) {
        super("Presets");
        withUiHint(UiHint.ICON, "bookmark");
        withDescription("Every saved translation-table preset across all generators, grouped "
            + "by the generator that created them.");
        withNoStructureHash();
        this.store = store;
        this.generators = generators;
        this.registry = registry;
        refresh();
        store.addChangeListener(() -> {
            refresh();
            onRefreshed.run();
        });
    }

    /** Runs after a store change has refreshed this node (e.g. to broadcast a tree change). */
    public void setOnRefreshed(Runnable r) {
        onRefreshed = r != null ? r : () -> {};
    }

    public synchronized void refresh() {
        List<Node> current = getChildren().collect(Collectors.toList());
        current.forEach(this::removeChild);
        for (TabGenerator gen : generators) {
            List<TabConfig> configs = store.listFor(gen);
            if (!configs.isEmpty()) {
                ContainerNode genNode = new ContainerNode(gen.getClass().getSimpleName());
                configs.forEach(cfg -> genNode.addChild(new TabConfigNode(cfg, gen, registry)));
                addChild(genNode);
            }
        }
    }
}
