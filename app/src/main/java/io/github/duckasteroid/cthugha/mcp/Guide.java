package io.github.duckasteroid.cthugha.mcp;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The hand-written guide for agents: how Cthugha works and how its internals map to the
 * parameters and actions they control, plus the workflows. Each topic is a Markdown file under
 * {@code /mcp/guide/} on the classpath, starting with a {@code # Title} line and a {@code > summary}
 * line. Served by the MCP {@code guide} tool; the workflow topics are also the MCP prompts.
 */
public final class Guide {

    /** Every topic, in reading order: concepts first, then workflows. */
    public static final List<String> TOPICS = List.of(
            "overview", "flame", "colour", "elements", "motion", "looks",
            "controller", "build_look", "curate_configs", "vj");

    private Guide() {}

    /** The topic's Markdown, or null if there is no such topic. */
    public static String topic(String name) {
        if (name == null || !TOPICS.contains(name)) return null;
        try (InputStream in = Guide.class.getResourceAsStream("/mcp/guide/" + name + ".md")) {
            if (in == null) throw new IllegalStateException("Missing guide topic resource: " + name);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Each topic's one-line summary (its {@code > } line), in reading order. */
    public static Map<String, String> index() {
        Map<String, String> out = new LinkedHashMap<>();
        for (String t : TOPICS) {
            out.put(t, topic(t).lines().filter(l -> l.startsWith("> ")).findFirst()
                    .map(l -> l.substring(2).strip()).orElse(""));
        }
        return out;
    }
}
