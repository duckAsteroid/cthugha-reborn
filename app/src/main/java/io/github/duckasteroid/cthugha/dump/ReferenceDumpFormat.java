package io.github.duckasteroid.cthugha.dump;

import com.asteroid.duck.opengl.util.keys.KeyRegistry;
import io.github.duckasteroid.cthugha.JCthugha;
import io.github.duckasteroid.cthugha.params.Node;
import io.github.duckasteroid.cthugha.reference.ParamReference;

import java.io.IOException;
import java.io.Writer;

/**
 * Writes the {@link ParamReference} — every path with its type, range, default, options,
 * description and key bindings, plus the templates for waves, animation packages and tab
 * generators — as pretty-printed JSON. Selected by {@code --dump-format=reference};
 * {@code --dump-live} adds each value's live state.
 */
public class ReferenceDumpFormat implements DumpFormat {

    private final boolean live;

    public ReferenceDumpFormat(boolean live) {
        this.live = live;
    }

    public boolean isLive() {
        return live;
    }

    @Override
    public void dump(Node root, KeyRegistry keys, Writer out) throws IOException {
        var bindings = root instanceof JCthugha app ? app.bindings : null;
        ParamReference reference = new ParamReference(root, bindings, keys);
        reference.getMapper().writerWithDefaultPrettyPrinter().writeValue(out, reference.build(live));
    }

    @Override
    public String toString() {
        return live ? "reference (live)" : "reference";
    }
}
