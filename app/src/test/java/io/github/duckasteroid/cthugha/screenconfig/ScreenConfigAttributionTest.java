package io.github.duckasteroid.cthugha.screenconfig;

import io.github.duckasteroid.cthugha.params.ContainerNode;
import io.github.duckasteroid.cthugha.params.action.Invoker;
import io.github.duckasteroid.cthugha.params.values.DoubleParameter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

/** The {@code created}/{@code saved} attribution {@link ScreenConfigStore} writes on named configs. */
class ScreenConfigAttributionTest {

    private static final Invoker AGENT = new Invoker("mcp", "claude-code", null, null);
    private static final Invoker PHONE = new Invoker("rest", "remote-ui", null, null);

    private static ContainerNode tree() {
        ContainerNode root = new ContainerNode("Root");
        root.addChild(new DoubleParameter("amplitude", 0, 10, 1.0));
        return root;
    }

    private static Clock at(String instant) {
        return Clock.fixed(Instant.parse(instant), ZoneOffset.UTC);
    }

    @Test
    void aNewConfigIsCreatedAndSavedByItsSaver(@TempDir Path dir) throws IOException {
        new ScreenConfigStore(dir, at("2026-12-28T19:40:00Z")).save("Drop", tree(), false, AGENT, null);

        ScreenConfig config = new ScreenConfigStore(dir).list().getFirst();
        assertEquals(new ScreenConfig.Attribution("2026-12-28T19:40:00Z", AGENT), config.saved);
        assertEquals(config.saved, config.created);
    }

    @Test
    void anOverwriteKeepsTheCreator(@TempDir Path dir) throws IOException {
        new ScreenConfigStore(dir, at("2026-12-27T10:00:00Z")).save("Drop", tree(), false, AGENT, null);
        new ScreenConfigStore(dir, at("2026-12-28T19:40:00Z")).save("Drop", tree(), true, PHONE, null);

        ScreenConfig config = new ScreenConfigStore(dir).list().getFirst();
        assertEquals(new ScreenConfig.Attribution("2026-12-27T10:00:00Z", AGENT), config.created);
        assertEquals(new ScreenConfig.Attribution("2026-12-28T19:40:00Z", PHONE), config.saved);
    }

    @Test
    void overwritingAnUnattributedConfigLeavesItsCreatorUnknown(@TempDir Path dir) throws IOException {
        Files.writeString(dir.resolve("old.json"), "{\"name\":\"Old\",\"params\":{\"amplitude\":2.0}}");
        ScreenConfigStore store = new ScreenConfigStore(dir);
        assertNull(store.list().getFirst().created, "a pre-attribution file loads with no attribution");

        store.save("Old", tree(), true, PHONE, null);

        ScreenConfig config = store.list().getFirst();
        assertNull(config.created);
        assertEquals(PHONE, config.saved.by());
    }

    @Test
    void theCurrentStateCarriesNoAttribution(@TempDir Path dir) throws IOException {
        new CurrentStateStore(dir).save(tree());
        String json = Files.readString(dir.resolve(".current.json"));
        assertFalse(json.contains("created") || json.contains("saved"), json);
    }

    @Test
    void invokerNamesTheClient() {
        assertEquals("claude-code", Invoker.clientName("claude-code", "Java-http-client/25"));
        assertEquals("curl/8.5", Invoker.clientName(" ", "curl/8.5"));
        assertEquals("unknown", Invoker.clientName(null, null));
        assertEquals("claude-code via MCP", AGENT.describe());
        assertEquals("Trigger 2 (trigger)", Invoker.trigger("Trigger 2").describe());
        assertEquals("key CTRL+S", Invoker.key("CTRL+S").describe());
    }

    @Test
    void notesAreSavedKeptOnABlankOverwriteAndEditable(@TempDir Path dir) throws IOException {
        ScreenConfigStore store = new ScreenConfigStore(dir);
        store.save("Drop", tree(), false, AGENT, "Slow spiral.\n\nSuits ambient intros.");
        assertEquals("Slow spiral.\n\nSuits ambient intros.", store.list().getFirst().notes);

        store.save("Drop", tree(), true, PHONE, "  ");
        assertEquals("Slow spiral.\n\nSuits ambient intros.", store.list().getFirst().notes,
                "a blank re-save keeps the notes");

        store.save("Drop", tree(), true, PHONE, "Faster now.");
        ScreenConfig config = store.list().getFirst();
        assertEquals("Faster now.", config.notes);

        ScreenConfig.Attribution saved = config.saved;
        store.setNotes(config, "Edited later.");
        ScreenConfig reread = store.list().getFirst();
        assertEquals("Edited later.", reread.notes);
        assertEquals(saved, reread.saved, "editing notes doesn't change who saved it");
    }

    @Test
    void subtitleNamesTheSaverAndADifferentCreator() {
        ScreenConfig config = new ScreenConfig();
        assertNull(ScreenConfigNode.subtitle(config, ZoneOffset.UTC), "no attribution, no subtitle");

        config.saved = new ScreenConfig.Attribution("2026-12-28T19:40:00Z",
                Invoker.remote("mcp", "claude-code", "Claude Opus 5.5"));
        config.created = config.saved;
        assertEquals("Claude Opus 5.5 · claude-code via MCP · 28 Dec 19:40",
                ScreenConfigNode.subtitle(config, ZoneOffset.UTC));

        config.created = new ScreenConfig.Attribution("2026-12-27T10:00:00Z", PHONE);
        assertEquals("Claude Opus 5.5 · claude-code via MCP · 28 Dec 19:40 (created by remote-ui via REST · 27 Dec)",
                ScreenConfigNode.subtitle(config, ZoneId.of("UTC")));
    }
}
