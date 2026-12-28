package io.github.duckasteroid.cthugha.feedback;

import io.github.duckasteroid.cthugha.eventlog.EventLog;
import io.github.duckasteroid.cthugha.params.Node;
import io.github.duckasteroid.cthugha.params.action.Action;
import io.github.duckasteroid.cthugha.params.action.ActionContext;
import io.github.duckasteroid.cthugha.params.action.Invoker;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FeedbackNodeTest {

    @TempDir
    Path dir;

    private final EventLog log = new EventLog();
    private final List<String> notes = new ArrayList<>();
    private final ActionContext ctx = new ActionContext() {
        @Override public void notify(String message) { notes.add(message); }
        @Override public Random rng() { return new Random(1); }
    };

    private FeedbackNode node() {
        return new FeedbackNode(log, () -> Map.of("bpm", 128.0), dir.resolve("preferences.md"));
    }

    private void press(FeedbackNode node, String name) {
        Node n = node.getChild(new String[] {name}).orElseThrow();
        ((Action) n).execute(ctx.withInvoker(Invoker.remote("rest", "remote-ui", null)));
    }

    @Test
    void verdictsAreLoggedWithTheAudioStateAndConfirmed() {
        FeedbackNode node = node();
        for (FeedbackNode.Verdict v : FeedbackNode.Verdict.values()) press(node, v.label);

        List<EventLog.Entry> entries = log.read(null, 100).events();
        assertEquals(FeedbackNode.Verdict.values().length, entries.size());
        EventLog.Entry love = entries.getFirst();
        assertEquals("feedback", love.kind());
        assertEquals("love_it", love.fields().get("verdict"));
        assertEquals("remote-ui", love.fields().get("client"));
        assertEquals(Map.of("bpm", 128.0), love.fields().get("audio"));
        assertEquals("undo", entries.getLast().fields().get("verdict"));
        assertTrue(notes.getFirst().contains("Love it"), notes.toString());
    }

    @Test
    void sendLogsTheMessageAndClearsIt() {
        FeedbackNode node = node();
        press(node, "Send");
        assertEquals(0, log.read(null, 10).events().size(), "an empty message sends nothing");

        node.message.setValue("keep the palette, lose the spiral");
        press(node, "Send");
        assertEquals("keep the palette, lose the spiral", log.read(null, 10).events().getFirst().fields().get("message"));
        assertEquals("", node.message.getValue());
    }

    @Test
    void preferencesAreKeptInTheirFileAcrossRestarts() throws IOException {
        node().preferences.setValue("No strobing.\n\nWarm palettes for ambient.");
        assertEquals("No strobing.\n\nWarm palettes for ambient.", Files.readString(dir.resolve("preferences.md")));
        assertEquals("No strobing.\n\nWarm palettes for ambient.", node().preferences.getValue());
        assertTrue(node().isPersistExcluded(), "not part of screen configs");
    }
}
