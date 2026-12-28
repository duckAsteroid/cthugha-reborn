package io.github.duckasteroid.cthugha.screenconfig;

import io.github.duckasteroid.cthugha.params.Node;
import io.github.duckasteroid.cthugha.params.ParamNode;
import io.github.duckasteroid.cthugha.params.UiHint;
import io.github.duckasteroid.cthugha.params.action.AbstractAction;
import io.github.duckasteroid.cthugha.params.values.StringParameter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Root node for the "Configs" tab: lists saved screen configs and lets the user capture the
 * current whole-tree state (waves, animations, palette, active tab generator, blur, etc.) under
 * a name.
 *
 * <h2>Param tree layout</h2>
 * <pre>
 * Configs (this node, excluded from persistence itself)
 *   ├── &lt;saved config&gt;  [ScreenConfigNode — Load / Delete], one per saved config
 *   ├── Save Name  [StringParameter, excluded from persistence]
 *   └── Save       [Action]
 * </pre>
 */
public class ScreenConfigLibraryNode extends ParamNode {

    private static final Logger LOG = LoggerFactory.getLogger(ScreenConfigLibraryNode.class);
    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss");

    private final ScreenConfigStore store;
    private final Node treeRoot;
    private final StringParameter saveName;
    private final StringParameter saveNotes;
    private final AbstractAction saveAction;

    /**
     * Name the user has already been warned would overwrite an existing config. Tapping Save
     * again with this exact (untouched) name confirms the overwrite; typing a different name, or
     * a successful save of any kind, clears it — see {@link #buildSaveAction()}.
     */
    private volatile String pendingOverwriteName;

    private volatile Runnable onTreeChanged = () -> {};

    public ScreenConfigLibraryNode(ScreenConfigStore store, Node treeRoot) {
        super("Configs");
        withUiHint(UiHint.ICON, "bookmark");
        withNoPersist();
        withDescription("Named snapshots of the whole parameter tree (waves, animations, "
            + "palette, active tab generator, blur, etc.); load one to instantly recall a "
            + "full look.");
        this.store = store;
        this.treeRoot = treeRoot;

        saveName = new StringParameter("Save Name", "");
        saveName.withNoPersist();
        saveName.withDescription("Name to save the current whole-tree state under. If left "
            + "blank, a timestamped name is generated.");
        saveNotes = new StringParameter("Save Notes", "");
        saveNotes.withNoPersist();
        saveNotes.withUiHint(UiHint.CONTROL_TYPE, UiHint.TEXT_AREA);
        saveNotes.withDescription("Notes to save with the config, a paragraph or more describing "
            + "the look and what it suits; cleared once saved. Left blank when overwriting, the "
            + "existing config's notes are kept.");
        saveAction = buildSaveAction();

        refresh();
    }

    /** Notified whenever the saved-config list changes, so the caller can broadcast a
     * {@code treeChanged} SSE event and let remote clients re-fetch the param tree — mirrors
     * {@code WaveSystem}/{@code BindingSystem}/{@code GeneratorRegistry}'s {@code setOnTreeChanged}. */
    public void setOnTreeChanged(Runnable r) { this.onTreeChanged = r != null ? r : () -> {}; }

    /** Rebuilds the list of saved-config children from disk. Call after any save or delete. */
    public void refresh() {
        List<Node> current = getChildren().collect(Collectors.toList());
        current.forEach(this::removeChild);
        for (ScreenConfig config : store.list()) {
            addChild(new ScreenConfigNode(config, store, treeRoot, this::refresh));
        }
        addChild(saveName);
        addChild(saveNotes);
        addChild(saveAction);
        onTreeChanged.run();
    }

    private AbstractAction buildSaveAction() {
        AbstractAction save = new AbstractAction("Save", ctx -> {
            String typed = saveName.getValue().trim();
            String name = typed.isEmpty()
                    ? "config_" + LocalDateTime.now().format(TIMESTAMP)
                    : typed;
            // A second consecutive Save with the exact same (unchanged) name confirms an
            // overwrite the first attempt warned about below — no SPA changes needed for this
            // "tap twice to confirm" flow, since Save Name isn't cleared while a warning is
            // pending (see the catch block).
            boolean confirmedOverwrite = name.equals(pendingOverwriteName);
            try {
                store.save(name, treeRoot, confirmedOverwrite, ctx.invoker(), saveNotes.getValue());
                pendingOverwriteName = null;
                saveName.setValue("");
                saveNotes.setValue("");
                refresh();
                ctx.notify("saved: " + name);
            } catch (ScreenConfigStore.ConfigAlreadyExistsException e) {
                pendingOverwriteName = name;
                ctx.notify("'" + name + "' already exists — tap Save again to overwrite");
            } catch (IOException e) {
                LOG.error("Failed to save screen config", e);
                ctx.notify("save failed");
            }
        });
        save.withUiHint(UiHint.ICON, "save");
        save.withDescription("Captures the entire current parameter tree as a named, reloadable "
            + "snapshot under Save Name (or an auto-generated name). Saving over an existing "
            + "name requires tapping Save twice to confirm.");
        return save;
    }
}
