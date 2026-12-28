package io.github.duckasteroid.cthugha.params.action;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Who ran an action: the {@code source} it came through ({@code rest}, {@code mcp},
 * {@code trigger}, {@code key}, or {@code unknown}); for a remote request, the {@code client} app
 * that sent it (from the {@code X-Cthugha-Client} header, else the {@code User-Agent}, e.g.
 * {@code remote-ui} or {@code claude-code}) and the {@code agent} it says it is running (MCP
 * {@code run_action}'s {@code agent} argument, e.g. {@code Claude Opus 5.5}); otherwise a
 * {@code detail} such as a trigger's name or a key. Client and agent are labels the caller chose,
 * not an authenticated identity.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Invoker(String source, String client, String agent, String detail) {

    /** Header a remote client names itself with. */
    public static final String CLIENT_HEADER = "X-Cthugha-Client";

    /** An action run with no known caller, e.g. from a test or an older code path. */
    public static final Invoker UNKNOWN = new Invoker("unknown", null, null, null);

    /** A REST or MCP request from {@code client}, optionally naming the {@code agent} behind it. */
    public static Invoker remote(String source, String client, String agent) {
        return new Invoker(source, client, agent == null || agent.isBlank() ? null : agent.trim(), null);
    }

    /** The trigger named {@code name} firing. */
    public static Invoker trigger(String name) {
        return new Invoker("trigger", null, null, name);
    }

    /** The key binding {@code key} (e.g. {@code CTRL+S}) being pressed. */
    public static Invoker key(String key) {
        return new Invoker("key", null, null, key);
    }

    /** The client name: {@code clientHeader} if set, else {@code userAgent}, else {@code unknown}. */
    public static String clientName(String clientHeader, String userAgent) {
        if (clientHeader != null && !clientHeader.isBlank()) return clientHeader.trim();
        if (userAgent != null && !userAgent.isBlank()) return userAgent.trim();
        return "unknown";
    }

    /**
     * A short human-readable form, the agent first when known: e.g.
     * {@code Claude Opus 5.5 · claude-code via MCP}, {@code remote-ui via REST},
     * {@code Trigger 2 (trigger)}, {@code key P}.
     */
    public String describe() {
        String s = source == null ? "unknown" : source;
        String how = switch (s) {
            case "mcp" -> orUnknown(client) + " via MCP";
            case "rest" -> orUnknown(client) + " via REST";
            case "trigger" -> (detail == null ? "a trigger" : detail) + " (trigger)";
            case "key" -> "key " + (detail == null ? "?" : detail);
            default -> "unknown";
        };
        return agent == null || agent.isBlank() ? how : agent + " · " + how;
    }

    private static String orUnknown(String v) {
        return v == null || v.isBlank() ? "unknown" : v;
    }
}
