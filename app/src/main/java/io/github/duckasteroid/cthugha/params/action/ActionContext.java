package io.github.duckasteroid.cthugha.params.action;

import java.util.Random;

/**
 * Minimal context passed to {@link Action#execute} — provides access to the aspects of
 * the running application that actions need, without coupling action implementations
 * to concrete app classes.
 *
 * <p>Sub-interfaces (e.g. {@code TabActionContext}) extend this with domain-specific methods.</p>
 *
 * <p>Each caller runs an action with a context naming who invoked it ({@link #withInvoker}): the
 * REST and MCP operations, triggers and key bindings. An implementation with more capabilities
 * than this interface overrides {@link #withInvoker} to return a copy of itself, so actions can
 * still cast the context to its sub-interfaces.</p>
 */
public interface ActionContext {
    /** Post a transient message to the on-screen notification overlay. */
    void notify(String message);

    /** Returns the application-wide random source. */
    Random rng();

    /** Who ran the action this context was passed to; {@link Invoker#UNKNOWN} if not known. */
    default Invoker invoker() {
        return Invoker.UNKNOWN;
    }

    /** This context, naming {@code invoker} as the caller. */
    default ActionContext withInvoker(Invoker invoker) {
        ActionContext base = this;
        return new ActionContext() {
            @Override public void notify(String message) { base.notify(message); }
            @Override public Random rng() { return base.rng(); }
            @Override public Invoker invoker() { return invoker; }
            @Override public ActionContext withInvoker(Invoker other) { return base.withInvoker(other); }
        };
    }
}
