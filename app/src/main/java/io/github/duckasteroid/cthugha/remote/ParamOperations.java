package io.github.duckasteroid.cthugha.remote;

import io.github.duckasteroid.cthugha.binding.BindingSystem;
import io.github.duckasteroid.cthugha.binding.ContinuousBinding;
import io.github.duckasteroid.cthugha.binding.EdgeTriggeredBinding;
import io.github.duckasteroid.cthugha.eventlog.EventLog;
import io.github.duckasteroid.cthugha.params.AbstractValue;
import io.github.duckasteroid.cthugha.params.CompilableValue;
import io.github.duckasteroid.cthugha.params.Node;
import io.github.duckasteroid.cthugha.params.ParamValues;
import io.github.duckasteroid.cthugha.params.action.Action;
import io.github.duckasteroid.cthugha.params.action.ActionContext;
import io.github.duckasteroid.cthugha.params.action.Invoker;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Random;

/**
 * The parameter-tree changes a remote client can make — set a value, run an action, randomise,
 * and create/edit/remove animations and triggers — shared by the REST API ({@link RemoteServer})
 * and the MCP tools ({@link io.github.duckasteroid.cthugha.mcp.McpTools}) so both validate the
 * same way and report the same errors.
 *
 * <p>Every operation returns a {@link Result}: on success the node to answer with (serialised by
 * the caller) plus any extra fields, on failure an HTTP-style status and an error code such as
 * {@code not_found}, {@code not_allowed} or {@code not_animatable}. Each successful change is
 * written to the {@link EventLog} as a {@code change} entry tagged with this instance's source
 * ({@code rest} or {@code mcp}).</p>
 */
public final class ParamOperations {

    /** The outcome of one operation: {@code node} and {@code extras} on success, {@code status}/{@code error} otherwise. */
    public record Result(int status, String error, Node node, Map<String, Object> extras) {
        static Result ok(Node node) {
            return new Result(200, null, node, new LinkedHashMap<>());
        }

        static Result fail(int status, String error) {
            return new Result(status, error, null, Map.of());
        }

        public boolean isOk() {
            return error == null;
        }

        Result with(String key, Object value) {
            extras.put(key, value);
            return this;
        }
    }

    private final Node root;
    private final BindingSystem bindings;
    private final ActionContext actionContext;
    private final Runnable onTreeChanged;
    private final EventLog eventLog;
    private final String source;

    /**
     * @param onTreeChanged run after an animation or trigger is created, edited or removed (e.g.
     *                      to send the remote UI a {@code treeChanged} event)
     * @param eventLog      where changes are logged; null to log nothing
     * @param source        tag for the log entries, e.g. {@code rest} or {@code mcp}
     */
    public ParamOperations(Node root, BindingSystem bindings, ActionContext actionContext,
                           Runnable onTreeChanged, EventLog eventLog, String source) {
        this.root = root;
        this.bindings = bindings;
        this.actionContext = actionContext;
        this.onTreeChanged = onTreeChanged;
        this.eventLog = eventLog;
        this.source = source;
    }

    /** Resolves a slash-separated path; the empty path is the root. */
    public Optional<Node> find(String path) {
        if (path == null || path.isEmpty()) return Optional.of(root);
        return root.getChild(path.split("/"));
    }

    /** Resolves a remote-visible node, or fails with {@code not_found}/{@code not_allowed}. */
    /** The node at {@code path}: {@code 404 not_found} if there is none, {@code 403 not_allowed} if it isn't remote-visible. */
    public Result node(String path) {
        return resolve(path);
    }

    private Result resolve(String path) {
        Optional<Node> node = find(path);
        if (node.isEmpty()) return Result.fail(404, "not_found");
        if (!node.get().isRemoteAllowed()) return Result.fail(403, "not_allowed");
        return Result.ok(node.get());
    }

    /** Sets a leaf from text, as typed (e.g. {@code "0.5"}, {@code "true"}, an enum option). */
    public Result setValue(String path, String value) {
        Result r = resolve(path);
        if (!r.isOk()) return r;
        Node node = r.node();
        if (value == null) return Result.fail(400, "missing_value");
        switch (ParamValues.applyText(node, value)) {
            case NOT_A_LEAF -> { return Result.fail(400, "not_a_leaf"); }
            case PARSE_ERROR -> { return Result.fail(400, "invalid_value"); }
            case OUT_OF_RANGE -> { return Result.fail(400, "value_out_of_range"); }
            case OK -> { }
        }
        log("set_value", path, "value", value);
        if (node instanceof CompilableValue cv && cv.getLastCompileError() != null) {
            r.with("compileError", cv.getLastCompileError());
        }
        if (node instanceof AbstractValue param && param.isControlled()) {
            r.with("warning", "controlled_by_animator");
        }
        return r;
    }

    /**
     * Runs the action at {@code path} with a context naming this instance's source,
     * {@code client} and (optionally) {@code agent} as the caller (see {@link Invoker}).
     */
    public Result runAction(String path, String client, String agent) {
        Result r = resolve(path);
        if (!r.isOk()) return r;
        if (!(r.node() instanceof Action action)) return Result.fail(400, "not_an_action");
        action.execute(actionContext.withInvoker(Invoker.remote(source, client, agent)));
        log("run_action", path, "client", client, "agent", agent);
        return r;
    }

    /** Randomises the node at {@code path} (a leaf or a whole subtree). */
    public Result randomise(String path) {
        Result r = resolve(path);
        if (!r.isOk()) return r;
        r.node().randomise(new Random());
        log("randomise", path);
        return r;
    }

    /** Resolves an {@link AbstractValue} target for an animation; {@code requireAnimatable} false accepts a non-animatable one (for removal). */
    private Result resolveAnimationTarget(String path, boolean requireAnimatable) {
        Result r = resolve(path);
        if (!r.isOk()) return r;
        if (!(r.node() instanceof AbstractValue value) || (requireAnimatable && !value.isAnimatable())) {
            return Result.fail(400, "not_animatable");
        }
        return r;
    }

    /** Animates the leaf at {@code path} with a continuous script (blank for the default). */
    public Result createAnimation(String path, String script) {
        Result r = resolveAnimationTarget(path, true);
        if (!r.isOk()) return r;
        if (bindings.findContinuousBindingFor(path).isPresent()) return Result.fail(409, "already_animated");
        bindings.addContinuous(path.replace('/', '›'), path, script == null ? "" : script);
        onTreeChanged.run();
        log("set_animation", path, "script", script);
        return r;
    }

    /** Edits the animation on {@code path}; a null argument is left unchanged. */
    public Result editAnimation(String path, String script, Boolean enabled) {
        Result r = resolveAnimationTarget(path, true);
        if (!r.isOk()) return r;
        Optional<ContinuousBinding> binding = bindings.findContinuousBindingFor(path);
        if (binding.isEmpty()) return Result.fail(404, "not_animated");
        if (script != null) binding.get().script.setValue(script);
        if (enabled != null) binding.get().enabled.setValue(enabled ? 1 : 0);
        onTreeChanged.run();
        log("edit_animation", path, "script", script, "enabled", enabled);
        return r;
    }

    /** Removes the animation on {@code path}, giving the leaf back its value from before. */
    public Result removeAnimation(String path) {
        Result r = resolveAnimationTarget(path, false);
        if (!r.isOk()) return r;
        Optional<ContinuousBinding> binding = bindings.findContinuousBindingFor(path);
        if (binding.isEmpty()) return Result.fail(404, "not_animated");
        bindings.removeBinding(binding.get());
        onTreeChanged.run();
        log("remove_animation", path);
        return r;
    }

    /** Resolves an {@link Action} or settable {@link AbstractValue} target for a trigger. */
    private Result resolveTriggerable(String path) {
        Result r = resolve(path);
        if (!r.isOk()) return r;
        if (!(r.node() instanceof Action) && !(r.node() instanceof AbstractValue)) {
            return Result.fail(400, "not_triggerable");
        }
        return r;
    }

    /**
     * Adds a trigger on {@code path}; a null cooldown is the default, a null value empty. The
     * result's {@code trigger} extra is the new trigger's name (e.g. {@code "Trigger 3"}).
     */
    public Result createTrigger(String path, String condition, Double cooldown, String value) {
        Result r = resolveTriggerable(path);
        if (!r.isOk()) return r;
        EdgeTriggeredBinding binding = bindings.addEdgeTriggered(condition == null ? "" : condition, path,
                cooldown == null ? EdgeTriggeredBinding.DEFAULT_COOLDOWN_SECONDS : cooldown,
                value == null ? "" : value);
        onTreeChanged.run();
        log("add_trigger", path, "trigger", binding.getName(), "condition", condition);
        return r.with("trigger", binding.getName());
    }

    /** Edits trigger {@code name} on {@code path}; a null argument is left unchanged. */
    public Result editTrigger(String path, String name, String condition, Double cooldown, String value,
                              Boolean enabled) {
        Result r = resolveTriggerable(path);
        if (!r.isOk()) return r;
        Optional<EdgeTriggeredBinding> binding = findTriggerOn(path, name);
        if (binding.isEmpty()) return Result.fail(404, "not_found");
        EdgeTriggeredBinding b = binding.get();
        if (condition != null) b.condition.setValue(condition);
        if (cooldown != null) b.cooldown.setValue(cooldown);
        if (value != null) b.value.setValue(value);
        if (enabled != null) b.enabled.setValue(enabled ? 1 : 0);
        onTreeChanged.run();
        log("edit_trigger", path, "trigger", name, "condition", condition);
        return r;
    }

    /** Removes trigger {@code name} from {@code path}. */
    public Result removeTrigger(String path, String name) {
        Result r = resolveTriggerable(path);
        if (!r.isOk()) return r;
        Optional<EdgeTriggeredBinding> binding = findTriggerOn(path, name);
        if (binding.isEmpty()) return Result.fail(404, "not_found");
        bindings.removeBinding(binding.get());
        onTreeChanged.run();
        log("remove_trigger", path, "trigger", name);
        return r;
    }

    /** A trigger by name, only if it currently targets {@code path} (rejects a stale reference to a retargeted or deleted one). */
    private Optional<EdgeTriggeredBinding> findTriggerOn(String path, String name) {
        return bindings.findEdgeTriggeredBindingByName(name)
                .filter(b -> b.target.getValue().equals(path));
    }

    private void log(String op, String path, Object... more) {
        if (eventLog == null) return;
        Object[] fields = new Object[6 + more.length];
        fields[0] = "op";
        fields[1] = op;
        fields[2] = "path";
        fields[3] = path;
        fields[4] = "source";
        fields[5] = source;
        System.arraycopy(more, 0, fields, 6, more.length);
        eventLog.log("change", fields);
    }
}
