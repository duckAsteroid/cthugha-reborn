package io.github.duckasteroid.cthugha.binding;

import io.github.duckasteroid.cthugha.params.Node;
import io.github.duckasteroid.cthugha.params.ParamValues;
import io.github.duckasteroid.cthugha.params.UiHint;
import io.github.duckasteroid.cthugha.params.action.Action;
import io.github.duckasteroid.cthugha.params.action.Invoker;
import io.github.duckasteroid.cthugha.params.values.DoubleParameter;
import io.github.duckasteroid.cthugha.params.values.StringParameter;

import java.util.Map;
import java.util.Optional;

/**
 * A {@link BindingMode#EDGE_TRIGGERED} binding: fires against its resolved {@link #target} when
 * a boolean {@link ConditionParameter} script (e.g. {@code "kick() > 0.7"}) transitions from
 * false to true, no more than once per {@link #cooldown} seconds. The target may be an
 * {@link Action} (executed) or any settable leaf (set to {@link #value}) — which behaviour
 * applies is decided purely by what {@link #target} resolves to at fire time, so there is no
 * separate "kind" field to drift out of sync with it.
 *
 * <p>If the target path doesn't resolve, or resolves to neither an {@link Action} nor a settable
 * leaf, {@link #status} is set to an explanatory message instead of silently doing nothing.</p>
 */
public final class EdgeTriggeredBinding extends Binding {

    public static final double DEFAULT_COOLDOWN_SECONDS = 0.15;

    public final ConditionParameter condition;
    public final DoubleParameter cooldown;
    /** Raw text applied (via {@link ParamValues}) when {@link #target} resolves to a settable leaf rather than an {@link Action}. Hidden from the generic tree render; the remote UI's inline {@code TriggerEditor} renders it with a control shaped to the target's own type. */
    public final StringParameter value;
    public final StringParameter status = new StringParameter("status", "OK");

    private boolean lastConditionState = false;
    private double lastFireTime = Double.NEGATIVE_INFINITY;

    EdgeTriggeredBinding(String name, String defaultCondition, String defaultTargetPath,
                          double defaultCooldown, String defaultValue, Map<String, Object> globalState) {
        super(name, BindingMode.EDGE_TRIGGERED, defaultTargetPath);
        this.condition = new ConditionParameter("condition", defaultCondition);
        this.condition.bindState(localState(), globalState);
        this.cooldown = new DoubleParameter("cooldown", 0.0, 10.0, defaultCooldown);
        this.value = new StringParameter("value", defaultValue);
        this.value.withUiHint(UiHint.HIDDEN, "true");

        condition.withDescription("Boolean expression evaluated each frame (e.g. \"kick() > 0.7\"). "
            + "The trigger fires once on the rising edge (false→true), no more than once per "
            + "cooldown period.");
        cooldown.withDescription("Minimum seconds between fires, even if the condition stays true.");
        status.withDescription("Read-only: whether the referenced target currently resolves.");

        initFields(getClass());
    }

    @Override
    protected void onInit() {
        condition.compile();
    }

    @Override
    void tick() {
        if (!enabled.value) return;
        BooleanTimeFunction fn = condition.getFunction();
        if (fn == null) return;
        double t = clock.elapsed();
        boolean state = fn.apply(t);
        boolean rising = state && !lastConditionState;
        lastConditionState = state;
        if (!rising || (t - lastFireTime) < cooldown.value) return;
        lastFireTime = t;

        Optional<Node> resolved = resolveTarget();
        if (resolved.isEmpty()) {
            setStatus("Target not found: " + target.getValue());
            logFiring("failed", null, status.getValue());
            return;
        }
        Node node = resolved.get();
        if (node instanceof Action a) {
            setStatus("OK");
            a.execute(actionContext.withInvoker(Invoker.trigger(getName())));
            logFiring("ran", null, null);
            return;
        }
        ParamValues.ApplyResult result = ParamValues.applyText(node, value.getValue());
        switch (result) {
            case OK -> setStatus("OK");
            case NOT_A_LEAF -> setStatus("Not an action or settable parameter: " + target.getValue());
            case OUT_OF_RANGE -> setStatus("Value out of range for " + target.getValue() + ": " + value.getValue());
            case PARSE_ERROR -> setStatus("Invalid value for " + target.getValue() + ": \"" + value.getValue() + "\"");
        }
        if (result == ParamValues.ApplyResult.OK) {
            logFiring("set", value.getValue(), null);
        } else {
            logFiring("failed", value.getValue(), status.getValue());
        }
    }

    /** Records this firing in the event log: {@code ran} (an action), {@code set} (a value) or {@code failed}. */
    private void logFiring(String result, String appliedValue, String reason) {
        var log = eventLog;
        if (log != null) {
            log.log("trigger", "binding", getName(), "target", target.getValue(),
                    "result", result, "value", appliedValue, "reason", reason);
        }
    }

    @Override
    protected String currentError() {
        return condition.getLastCompileError();
    }

    private void setStatus(String s) {
        if (!s.equals(status.getValue())) {
            status.setValue(s);
        }
    }
}
