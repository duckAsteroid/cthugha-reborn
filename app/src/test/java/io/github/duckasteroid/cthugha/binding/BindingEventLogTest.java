package io.github.duckasteroid.cthugha.binding;

import com.asteroid.duck.opengl.util.timer.Clock;
import io.github.duckasteroid.cthugha.eventlog.EventLog;
import io.github.duckasteroid.cthugha.params.ParamNode;
import io.github.duckasteroid.cthugha.params.action.AbstractAction;
import io.github.duckasteroid.cthugha.params.action.ActionContext;
import io.github.duckasteroid.cthugha.params.values.DoubleParameter;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What {@link BindingSystem} writes to its {@link EventLog}: trigger firings, and binding errors as they appear and clear. */
class BindingEventLogTest {

    private static class Root extends ParamNode {
        final DoubleParameter amplitude = new DoubleParameter("Amplitude", 0.0, 10.0, 2.0);
        final AbstractAction ping = new AbstractAction("Ping", ctx -> { });
        final BindingSystem bindings = new BindingSystem();

        Root() {
            super("Root");
            addChild(amplitude);
            addChild(ping);
            addChild(bindings);
        }
    }

    private static final ActionContext CTX = new ActionContext() {
        @Override public void notify(String message) { }
        @Override public Random rng() { return new Random(1); }
    };

    private static List<Map<String, Object>> entries(EventLog log) {
        return log.read(0L, 100).events().stream().map(EventLog.Entry::toMap).toList();
    }

    @Test
    void logsTriggerFirings() {
        Root root = new Root();
        EventLog log = new EventLog();
        root.bindings.setEventLog(log);
        Clock clock = () -> 0.0;
        root.bindings.init(clock, root, CTX);
        root.bindings.addEdgeTriggered("true", "Ping", 0.0, "");
        root.bindings.addEdgeTriggered("true", "Amplitude", 0.0, "7");
        root.bindings.addEdgeTriggered("true", "Missing", 0.0, "");

        root.bindings.tick();

        List<Map<String, Object>> e = entries(log);
        assertEquals(3, e.size());
        assertEquals("trigger", e.get(0).get("kind"));
        assertEquals("ran", e.get(0).get("result"));
        assertEquals("set", e.get(1).get("result"));
        assertEquals("7", e.get(1).get("value"));
        assertEquals("failed", e.get(2).get("result"));
        assertEquals("Target not found: Missing", e.get(2).get("reason"));
    }

    @Test
    void logsAnErrorWhenItAppearsAndWhenItClears() {
        Root root = new Root();
        EventLog log = new EventLog();
        root.bindings.setEventLog(log);
        root.bindings.init(() -> 0.0, root, CTX);
        ContinuousBinding binding = root.bindings.addContinuous("a", "Amplitude", "0.5");

        root.bindings.tick();
        assertTrue(entries(log).isEmpty(), "no error, nothing logged");

        binding.script.setValue("this is not java");
        root.bindings.tick();
        root.bindings.tick();
        List<Map<String, Object>> e = entries(log);
        assertEquals(1, e.size(), "logged once, not every tick");
        assertEquals("binding_error", e.getFirst().get("kind"));
        assertNotNull(e.getFirst().get("error"));

        binding.script.setValue("0.25");
        root.bindings.tick();
        e = entries(log);
        assertEquals(2, e.size());
        assertEquals(Boolean.TRUE, e.get(1).get("cleared"));
    }
}
