package io.github.duckasteroid.cthugha.reference;

import com.asteroid.duck.opengl.util.keys.KeyAction;
import com.asteroid.duck.opengl.util.keys.KeyRegistry;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.github.duckasteroid.cthugha.binding.BindingSystem;
import io.github.duckasteroid.cthugha.display.wave.WaveSystem;
import io.github.duckasteroid.cthugha.dump.KeyFormatUtil;
import io.github.duckasteroid.cthugha.params.AbstractValue;
import io.github.duckasteroid.cthugha.params.Node;
import io.github.duckasteroid.cthugha.params.StringValue;
import io.github.duckasteroid.cthugha.params.UiHint;
import io.github.duckasteroid.cthugha.params.action.Action;
import io.github.duckasteroid.cthugha.params.transform.animation.AnimationList;
import io.github.duckasteroid.cthugha.params.transform.animation.AnimationType;
import io.github.duckasteroid.cthugha.params.values.EnumParameter;
import io.github.duckasteroid.cthugha.remote.ParamSerializer;
import io.github.duckasteroid.cthugha.tab.GeneratorRegistry;
import io.github.duckasteroid.cthugha.tab.TabGenerator;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Builds the parameter reference: a flat, documentation-oriented description of the parameter
 * tree, shared by the {@code GET /api/v1/reference} endpoint, the {@code --dump-format=reference}
 * dump and the remote UI's reference page.
 *
 * <p>The result is a JSON object with two arrays:</p>
 * <ul>
 *   <li>{@code entries} — one per remote-visible node of the live tree, in tree order, keyed by
 *       its full {@code path} (the path bindings, key bindings and the REST API use). Each says
 *       what the node is and how it may be set: {@code type}, {@code min}/{@code max},
 *       {@code default}, {@code scale}, enum {@code options} (set an enum by option index),
 *       {@code animatable}, {@code persisted} (captured by screen configs), {@code keys} and
 *       {@code description}. A field that doesn't apply to a node is omitted.</li>
 *   <li>{@code templates} — one per kind of subtree created at runtime (waves, animation
 *       packages, tab generators): what the kind is, where instances live, how to create and
 *       remove one as API steps, and every option with its own description and entries (paths
 *       relative to the instance). Option entries come from detached instances built the way the
 *       app builds them; building them changes nothing in the live tree.</li>
 * </ul>
 *
 * <p>With {@code live}, value entries also carry the live state the parameter API reports —
 * {@code value}, {@code controlled}, {@code animation} and {@code triggers} — in the same shapes
 * as {@code GET /api/v1/params}.</p>
 */
public final class ParamReference {

    private final Node root;
    private final KeyRegistry keys;
    private final ParamSerializer serializer;
    private final ObjectMapper mapper;

    /**
     * @param root     the parameter tree root (excluded from paths)
     * @param bindings the binding system, for live {@code animation}/{@code triggers}; may be
     *                 {@code null}
     * @param keys     the key registry whose bindings fill {@code keys}; may be {@code null}
     */
    public ParamReference(Node root, BindingSystem bindings, KeyRegistry keys) {
        this.root = root;
        this.keys = keys;
        this.serializer = new ParamSerializer(bindings);
        this.mapper = serializer.getMapper();
    }

    /** The JSON mapper the reference is built with. */
    public ObjectMapper getMapper() {
        return mapper;
    }

    /** Builds the reference; {@code live} adds each value's live state. */
    public ObjectNode build(boolean live) {
        Map<String, List<String>> keysByPath = keysByPath();
        List<Located<WaveSystem>> waveSystems = new ArrayList<>();
        List<Located<AnimationList>> animationLists = new ArrayList<>();
        List<Located<GeneratorRegistry>> registries = new ArrayList<>();

        ArrayNode entries = mapper.createArrayNode();
        root.getChildren().filter(Node::isRemoteAllowed).forEach(child -> walk(child, child.getName(),
                true, live, keysByPath, entries, waveSystems, animationLists, registries));

        ArrayNode templates = mapper.createArrayNode();
        if (!waveSystems.isEmpty()) templates.add(waveTemplate(waveSystems));
        if (!animationLists.isEmpty()) templates.add(animationTemplate(animationLists));
        if (!registries.isEmpty()) templates.add(generatorTemplate(registries));

        ObjectNode doc = mapper.createObjectNode();
        doc.set("entries", entries);
        doc.set("templates", templates);
        return doc;
    }

    private record Located<T>(String path, T node) {}

    private void walk(Node node, String path, boolean persistedAbove, boolean live,
                      Map<String, List<String>> keysByPath, ArrayNode out,
                      List<Located<WaveSystem>> waves, List<Located<AnimationList>> animations,
                      List<Located<GeneratorRegistry>> registries) {
        boolean persisted = persistedAbove && !node.isPersistExcluded();
        ObjectNode entry = entry(node, path, persisted);
        entry.set("keys", keysArray(keysByPath.get(path)));
        if (live) addLiveState(entry, node);
        out.add(entry);

        if (node instanceof WaveSystem ws) waves.add(new Located<>(path, ws));
        if (node instanceof AnimationList al) animations.add(new Located<>(path, al));
        if (node instanceof GeneratorRegistry gr) registries.add(new Located<>(path, gr));

        if (isContainer(node)) {
            node.getChildren().filter(Node::isRemoteAllowed).forEach(child -> walk(child,
                    path + "/" + child.getName(), persisted, live, keysByPath, out,
                    waves, animations, registries));
        }
    }

    private static boolean isContainer(Node node) {
        return !(node instanceof Action) && !(node instanceof AbstractValue) && !(node instanceof StringValue);
    }

    /** The contract fields of one node, without keys or live state. */
    private ObjectNode entry(Node node, String path, boolean persisted) {
        ObjectNode e = mapper.createObjectNode();
        e.put("path", path);
        e.put("type", node.getNodeType().name());
        if (node instanceof AbstractValue value) {
            e.put("min", value.getMin().doubleValue());
            e.put("max", value.getMax().doubleValue());
            e.put("default", value.getDefaultValue().doubleValue());
            String scale = node.getUiHints().get(UiHint.SCALE);
            if (scale != null) e.put("scale", scale);
            if (value instanceof EnumParameter<?> ep) {
                ArrayNode options = mapper.createArrayNode();
                ep.getOptions().forEach(options::add);
                e.set("options", options);
            }
            e.put("animatable", value.isAnimatable());
        }
        if (!(node instanceof Action)) e.put("persisted", persisted);
        String description = node.getDescription();
        if (description != null && !description.isBlank()) e.put("description", description);
        return e;
    }

    private void addLiveState(ObjectNode entry, Node node) {
        if (isContainer(node)) return;
        // Leaves and actions serialise without children, so this is cheap.
        ObjectNode serialized = serializer.serialize(node);
        for (String field : List.of("value", "controlled", "animation", "triggers")) {
            JsonNode v = serialized.get(field);
            if (v != null) entry.set(field, v);
        }
    }

    // -------------------------------------------------------------------------
    // Templates
    // -------------------------------------------------------------------------

    private ObjectNode waveTemplate(List<Located<WaveSystem>> systems) {
        Located<WaveSystem> first = systems.get(0);
        ObjectNode t = template("wave", "Wave", first.node().getDescription(), paths(systems),
                "{Type} {N}, e.g. \"Spectrum 1\": the option's label and the next free number for it.");
        t.set("create", steps(
                step("set", "{parent}/New Type", "{option index}"),
                step("run", "{parent}/New Wave", null)));
        t.set("remove", steps(step("run", "{parent}/{instance}/Delete", null)));
        ArrayNode options = mapper.createArrayNode();
        WaveSystem.WaveType[] types = WaveSystem.WaveType.values();
        for (int i = 0; i < types.length; i++) {
            WaveSystem.WaveType type = types[i];
            Node instance = type.newInstance(type.label());
            options.add(option(i, type.name(), type.label(), type.description(), instance));
        }
        t.set("options", options);
        return t;
    }

    private ObjectNode animationTemplate(List<Located<AnimationList>> lists) {
        Located<AnimationList> first = lists.get(0);
        ObjectNode t = template("animation", "Animation package", first.node().getDescription(),
                paths(lists),
                "{Package} {N}, e.g. \"Orbit 1\": the option's label and the next free number for it.");
        t.set("create", steps(
                step("set", "{parent}/Animation", "{option index}"),
                step("run", "{parent}/Add animation", null)));
        t.set("remove", steps(step("run", "{parent}/{instance}/Delete", null)));
        ArrayNode options = mapper.createArrayNode();
        AnimationType[] types = AnimationType.values();
        for (int i = 0; i < types.length; i++) {
            AnimationType type = types[i];
            Node instance = type.newInstance(type.label());
            options.add(option(i, type.name(), type.label(), type.description(), instance));
        }
        t.set("options", options);
        return t;
    }

    private ObjectNode generatorTemplate(List<Located<GeneratorRegistry>> registries) {
        GeneratorRegistry first = registries.get(0).node();
        String description = first.getChild("Generator").map(Node::getDescription).orElse(null);
        ObjectNode t = template("generator", "Tab generator", description, paths(registries),
                "The selected generator's parameters sit under {parent}/{instance}, named by the "
                + "option's instanceName. Each registry has exactly one generator selected.");
        t.set("create", steps(step("set", "{parent}/Generator", "{option index}")));
        t.put("remove", "Selecting another generator replaces the current one; there is no "
                + "separate remove step.");
        ArrayNode options = mapper.createArrayNode();
        List<TabGenerator> sources = first.getSources();
        for (int i = 0; i < sources.size(); i++) {
            TabGenerator g = sources.get(i);
            options.add(option(i, g.getClass().getSimpleName(), g.getClass().getSimpleName(),
                    g.getDescription(), g));
        }
        t.set("options", options);
        return t;
    }

    private ObjectNode template(String kind, String title, String description, ArrayNode parents,
                                String naming) {
        ObjectNode t = mapper.createObjectNode();
        t.put("kind", kind);
        t.put("title", title);
        if (description != null && !description.isBlank()) t.put("description", description);
        t.set("parents", parents);
        t.put("naming", naming);
        return t;
    }

    private ObjectNode option(int index, String name, String label, String description, Node instance) {
        ObjectNode o = mapper.createObjectNode();
        o.put("index", index);
        o.put("name", name);
        o.put("label", label);
        o.put("instanceName", instance.getName());
        if (description != null && !description.isBlank()) o.put("description", description);
        ArrayNode entries = mapper.createArrayNode();
        instance.getChildren().filter(Node::isRemoteAllowed)
                .forEach(child -> walkRelative(child, child.getName(), entries));
        o.set("entries", entries);
        return o;
    }

    /** Like {@link #walk} for a detached instance: relative paths, no keys, no live state. */
    private void walkRelative(Node node, String path, ArrayNode out) {
        out.add(entry(node, path, !node.isPersistExcluded()));
        if (isContainer(node)) {
            node.getChildren().filter(Node::isRemoteAllowed)
                    .forEach(child -> walkRelative(child, path + "/" + child.getName(), out));
        }
    }

    private ArrayNode paths(List<? extends Located<?>> located) {
        ArrayNode arr = mapper.createArrayNode();
        located.forEach(l -> arr.add(l.path()));
        return arr;
    }

    private ArrayNode steps(ObjectNode... steps) {
        ArrayNode arr = mapper.createArrayNode();
        for (ObjectNode s : steps) arr.add(s);
        return arr;
    }

    private ObjectNode step(String op, String path, String value) {
        ObjectNode s = mapper.createObjectNode();
        s.put("op", op);
        s.put("path", path);
        if (value != null) s.put("value", value);
        return s;
    }

    // -------------------------------------------------------------------------
    // Key bindings
    // -------------------------------------------------------------------------

    /** Each key binding's combination, by the node path it targets (its description). */
    private Map<String, List<String>> keysByPath() {
        Map<String, List<String>> map = new HashMap<>();
        if (keys == null) return map;
        for (KeyAction action : keys) {
            String target = action.getDescription();
            if (target == null) continue;
            map.computeIfAbsent(target.trim(), k -> new ArrayList<>())
               .add(KeyFormatUtil.format(action.getCombination()));
        }
        return map;
    }

    private ArrayNode keysArray(List<String> combos) {
        ArrayNode arr = mapper.createArrayNode();
        if (combos != null) combos.forEach(arr::add);
        return arr;
    }
}
