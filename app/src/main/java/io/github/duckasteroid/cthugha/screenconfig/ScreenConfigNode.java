package io.github.duckasteroid.cthugha.screenconfig;

import io.github.duckasteroid.cthugha.params.Node;
import io.github.duckasteroid.cthugha.params.ParamNode;
import io.github.duckasteroid.cthugha.params.UiHint;
import io.github.duckasteroid.cthugha.params.action.AbstractAction;
import io.github.duckasteroid.cthugha.params.values.StringParameter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Locale;

/**
 * A container node representing one saved screen config.
 *
 * <p>Named after the config's display name. Its description, shown as a subtitle, says who
 * saved it and when (see {@link #subtitle}). Its children:</p>
 * <ul>
 *   <li><b>Notes</b> — the config's free-text notes; editing them rewrites only that field of
 *       the file.</li>
 *   <li><b>Load</b> — applies the config's captured params to {@code treeRoot}.</li>
 *   <li><b>Delete</b> — removes the config from disk and refreshes the parent
 *       {@link ScreenConfigLibraryNode}.</li>
 * </ul>
 */
public class ScreenConfigNode extends ParamNode {

    private static final Logger LOG = LoggerFactory.getLogger(ScreenConfigNode.class);
    private static final DateTimeFormatter DAY_TIME = DateTimeFormatter.ofPattern("d MMM HH:mm", Locale.UK);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM", Locale.UK);

    public ScreenConfigNode(ScreenConfig config, ScreenConfigStore store, Node treeRoot, Runnable onDeleted) {
        super(config.name);
        String subtitle = subtitle(config, ZoneId.systemDefault());
        if (subtitle != null) {
            withDescription(subtitle);
            withUiHint(UiHint.SUBTITLE, "true");
        }

        StringParameter notes = new StringParameter("Notes", config.notes == null ? "" : config.notes);
        notes.withUiHint(UiHint.CONTROL_TYPE, UiHint.TEXT_AREA);
        notes.withDescription("Free-text notes describing this config, a paragraph or more: what "
            + "it looks like, what music it suits. Editing them doesn't change who saved it.");
        notes.addChangeListener(() -> {
            if (notes.getValue().strip().equals(config.notes == null ? "" : config.notes)) return;
            try {
                store.setNotes(config, notes.getValue());
            } catch (IOException e) {
                LOG.error("Failed to save the notes of screen config '{}'", config.name, e);
            }
        });
        addChild(notes);

        AbstractAction load = new AbstractAction("Load", ctx -> {
            store.load(config, treeRoot);
            ctx.notify("Loaded: " + config.name);
        });
        load.withUiHint(UiHint.ICON, "folder-open");
        load.withDescription("Restores this saved config's captured parameter values across "
            + "the whole tree (waves, animations, palette, tab generator, blur, etc.).");
        addChild(load);

        AbstractAction delete = new AbstractAction("Delete", ctx -> {
            try {
                store.delete(config);
                onDeleted.run();
                ctx.notify("Deleted: " + config.name);
            } catch (IOException e) {
                LOG.error("Failed to delete screen config '{}'", config.name, e);
                ctx.notify("Delete failed: " + config.name);
            }
        });
        delete.withUiHint(UiHint.ICON, "trash-2");
        delete.withDescription("Permanently removes this saved config from disk.");
        addChild(delete);
    }

    /**
     * Who saved {@code config} and when, e.g.
     * {@code Claude Opus 5.5 · claude-code via MCP · 28 Dec 19:40 (created by remote-ui via REST · 27 Dec)},
     * the creator only when it differs from the last save; null for a config with no attribution.
     */
    static String subtitle(ScreenConfig config, ZoneId zone) {
        if (config.saved == null) return null;
        StringBuilder sb = new StringBuilder(by(config.saved)).append(" · ").append(when(config.saved, DAY_TIME, zone));
        if (config.created != null && !config.created.equals(config.saved)) {
            sb.append(" (created by ").append(by(config.created)).append(" · ")
              .append(when(config.created, DAY, zone)).append(')');
        }
        return sb.toString();
    }

    private static String by(ScreenConfig.Attribution a) {
        return a.by() == null ? "unknown" : a.by().describe();
    }

    private static String when(ScreenConfig.Attribution a, DateTimeFormatter format, ZoneId zone) {
        try {
            return format.format(Instant.parse(a.at()).atZone(zone));
        } catch (DateTimeParseException | NullPointerException e) {
            return "?";
        }
    }
}
