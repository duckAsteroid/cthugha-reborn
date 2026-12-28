package io.github.duckasteroid.cthugha.mcp;

import com.asteroid.duck.opengl.util.timer.StaticClock;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.duckasteroid.cthugha.binding.BindingSystem;
import io.github.duckasteroid.cthugha.eventlog.EventLog;
import io.github.duckasteroid.cthugha.params.ContainerNode;
import io.github.duckasteroid.cthugha.params.action.AbstractAction;
import io.github.duckasteroid.cthugha.params.action.ActionContext;
import io.github.duckasteroid.cthugha.params.action.Invoker;
import io.github.duckasteroid.cthugha.params.values.DoubleParameter;
import io.github.duckasteroid.cthugha.params.values.StringParameter;
import io.github.duckasteroid.cthugha.remote.RemoteConfig;
import io.github.duckasteroid.cthugha.remote.RemoteEventBroadcaster;
import io.github.duckasteroid.cthugha.remote.RemoteServer;
import io.github.duckasteroid.cthugha.remote.TokenStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Talks MCP over HTTP to a real {@link RemoteServer} on an ephemeral port: the SDK's servlet
 * transport running in Javalin's Jetty, behind the bearer token, with a hand-built param tree.
 */
class McpEndpointTest {

    private static final String TOKEN = "test-token";

    private final ObjectMapper mapper = new ObjectMapper();
    private final HttpClient http = HttpClient.newHttpClient();
    private final AtomicBoolean pinged = new AtomicBoolean();
    private final java.util.concurrent.atomic.AtomicReference<Invoker> invoker = new java.util.concurrent.atomic.AtomicReference<>();
    private final AtomicInteger captures = new AtomicInteger();
    private DoubleParameter amplitude;
    private EventLog eventLog;
    private RemoteServer server;
    private String base;
    private int nextId = 1;

    @BeforeEach
    void setUp() throws Exception {
        ContainerNode root = new ContainerNode("Root");
        amplitude = new DoubleParameter("Amplitude", 0, 10, 2.0);
        root.addChild(amplitude);
        root.addChild(new StringParameter("Quote", "hello"));
        root.addChild(new AbstractAction("Ping", ctx -> {
            pinged.set(true);
            invoker.set(ctx.invoker());
        }));
        ActionContext actionContext = new ActionContext() {
            @Override public void notify(String message) { }
            @Override public Random rng() { return new Random(1); }
        };
        BindingSystem bindings = new BindingSystem();
        root.addChild(bindings);
        bindings.init(new StaticClock(0.0, 0.0), root, actionContext);
        eventLog = new EventLog();
        bindings.setEventLog(eventLog);

        this.root = root;
        this.bindings = bindings;
        this.actionContext = actionContext;
        startServer(config -> { });
    }

    private ContainerNode root;
    private BindingSystem bindings;
    private ActionContext actionContext;

    private void startServer(java.util.function.Consumer<RemoteConfig> configure) {
        TokenStore tokenStore = new TokenStore(TOKEN);
        tokenStore.rotate("http://localhost");
        RemoteConfig config = new RemoteConfig();
        config.port = 0;
        configure.accept(config);
        server = new RemoteServer(root, bindings, tokenStore, new RemoteEventBroadcaster(), config, actionContext,
                () -> true);
        server.setEventLog(eventLog);
        server.setAgentServices(new AgentServices() {
            @Override public Map<String, Object> audioState() {
                return Map.of("bpm", 120.0);
            }

            @Override public CompletableFuture<Capture> capture(int longEdge) {
                captures.incrementAndGet();
                BufferedImage image = new BufferedImage(longEdge, longEdge / 2, BufferedImage.TYPE_INT_RGB);
                image.setRGB(0, 0, Color.RED.getRGB());
                return CompletableFuture.completedFuture(new Capture(image, 1.5, audioState()));
            }
        });
        server.start();
        base = "http://localhost:" + server.port();
    }

    @AfterEach
    void tearDown() {
        server.stop();
    }

    private String clientHeader;

    private HttpResponse<String> post(String body, String token) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + "/mcp"))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofString(body));
        if (token != null) b.header("Authorization", "Bearer " + token);
        if (clientHeader != null) b.header(Invoker.CLIENT_HEADER, clientHeader);
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    private JsonNode rpc(String method, Map<String, Object> params) throws Exception {
        String body = mapper.writeValueAsString(Map.of("jsonrpc", "2.0", "id", nextId++, "method", method,
                "params", params));
        HttpResponse<String> resp = post(body, TOKEN);
        assertEquals(200, resp.statusCode(), resp.body());
        return mapper.readTree(resp.body());
    }

    private JsonNode call(String tool, Map<String, Object> args) throws Exception {
        return rpc("tools/call", Map.of("name", tool, "arguments", args)).get("result");
    }

    /** The JSON in a tool result's first text content. */
    private JsonNode textOf(JsonNode result) throws Exception {
        for (JsonNode c : result.get("content")) {
            if (c.get("type").asText().equals("text")) return mapper.readTree(c.get("text").asText());
        }
        throw new AssertionError("no text content: " + result);
    }

    private HttpResponse<String> get(String path) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create(base + path))
                .header("Authorization", "Bearer " + TOKEN).GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void mcpSwitchedOffLeavesTheApiUp() throws Exception {
        server.stop();
        startServer(config -> config.mcp = false);
        assertEquals(404, post("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"ping\"}", TOKEN).statusCode());
        assertEquals(200, get("/api/v1/params/Amplitude").statusCode());
    }

    @Test
    void uiSwitchedOffServesNoBundleButKeepsApiAndMcp() throws Exception {
        server.stop();
        startServer(config -> config.ui = false);
        assertEquals(404, get("/").statusCode());
        assertEquals(200, get("/api/v1/params/Amplitude").statusCode());
        assertFalse(call("set_value", Map.of("path", "Amplitude", "value", 1)).path("isError").asBoolean());
    }

    @Test
    void actionsKnowWhoRanThem() throws Exception {
        clientHeader = "claude-code";
        call("run_action", Map.of("path", "Ping"));
        assertEquals(new Invoker("mcp", "claude-code", null, null), invoker.get());
        call("run_action", Map.of("path", "Ping", "agent", "Claude Opus 5.5"));
        assertEquals(new Invoker("mcp", "claude-code", "Claude Opus 5.5", null), invoker.get());

        http.send(HttpRequest.newBuilder(URI.create(base + "/api/v1/params/Ping/execute"))
                .header("Authorization", "Bearer " + TOKEN).header(Invoker.CLIENT_HEADER, "remote-ui")
                .POST(HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(new Invoker("rest", "remote-ui", null, null), invoker.get());

        http.send(HttpRequest.newBuilder(URI.create(base + "/api/v1/params/Ping/execute"))
                .header("Authorization", "Bearer " + TOKEN).header("User-Agent", "my-script/1")
                .POST(HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofString());
        assertEquals("my-script/1", invoker.get().client(), "without the header, the User-Agent names the client");
    }

    @Test
    void guideListsTopicsAndServesThem() throws Exception {
        JsonNode topics = textOf(call("guide", Map.of())).get("topics");
        assertTrue(topics.has("overview") && topics.has("controller"), topics.toString());
        JsonNode overview = call("guide", Map.of("topic", "overview"));
        assertTrue(overview.at("/content/0/text").asText().startsWith("# Overview"));
        assertEquals("no_such_topic", textOf(call("guide", Map.of("topic", "nope"))).get("error").asText());
    }

    @Test
    void promptsAreListedAndCarryTheirWorkflowAndArguments() throws Exception {
        JsonNode prompts = rpc("prompts/list", Map.of()).at("/result/prompts");
        var names = new java.util.HashSet<String>();
        prompts.forEach(p -> names.add(p.get("name").asText()));
        assertEquals(java.util.Set.of("controller", "build_look", "curate_configs", "vj"), names);

        JsonNode got = rpc("prompts/get", Map.of("name", "controller", "arguments", Map.of("mood", "icy and slow")))
                .at("/result/messages/0/content/text");
        assertTrue(got.asText().contains("# Controller"), got.asText());
        assertTrue(got.asText().endsWith("Mood: icy and slow"), got.asText());
    }

    @Test
    void waitForReturnsTheNextMatchingEvent() throws Exception {
        long since = textOf(call("events", Map.of("limit", 1))).get("next").asLong();
        Thread.ofVirtual().start(() -> {
            try {
                Thread.sleep(300);
            } catch (InterruptedException ignored) { }
            eventLog.log("music", "type", "section_change");
            eventLog.log("music", "type", "drop");
        });
        long start = System.nanoTime();
        JsonNode r = textOf(call("wait_for", Map.of("types", List.of("drop"), "since", since, "timeout", 10)));
        assertTrue((System.nanoTime() - start) / 1e9 < 5, "woke on the event, not the timeout");
        assertEquals(1, r.get("events").size(), r.toString());
        assertEquals("drop", r.at("/events/0/type").asText());
        assertEquals(120.0, r.at("/audio/bpm").asDouble(), "with the audio state");

        JsonNode timedOut = textOf(call("wait_for", Map.of("kinds", List.of("feedback"), "timeout", 0.2)));
        assertTrue(timedOut.get("timed_out").asBoolean());
        assertEquals("invalid_timeout", textOf(call("wait_for", Map.of("timeout", 500))).get("error").asText());
    }

    @Test
    void aThirdConcurrentWaitIsRefused() throws Exception {
        var pool = java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor();
        var a = pool.submit(() -> call("wait_for", Map.of("timeout", 3)));
        var b = pool.submit(() -> call("wait_for", Map.of("timeout", 3)));
        Thread.sleep(500);
        assertEquals("too_many_waits", textOf(call("wait_for", Map.of("timeout", 1))).get("error").asText());
        eventLog.log("change", "op", "test");
        assertEquals(1, textOf(a.get()).get("events").size());
        assertEquals(1, textOf(b.get()).get("events").size());
        pool.close();
    }

    @Test
    void rejectsMissingOrWrongToken() throws Exception {
        String init = "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"ping\"}";
        assertEquals(401, post(init, null).statusCode());
        assertEquals(401, post(init, "wrong").statusCode());
    }

    @Test
    void getIsNotAllowed() throws Exception {
        HttpResponse<String> resp = http.send(HttpRequest.newBuilder(URI.create(base + "/mcp"))
                .header("Authorization", "Bearer " + TOKEN).GET().build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(405, resp.statusCode());
    }

    @Test
    void initializeAndListTools() throws Exception {
        JsonNode init = rpc("initialize", Map.of("protocolVersion", "2025-06-18", "capabilities", Map.of(),
                "clientInfo", Map.of("name", "test", "version", "1")));
        assertEquals("cthugha-reborn", init.at("/result/serverInfo/name").asText());

        JsonNode tools = rpc("tools/list", Map.of()).at("/result/tools");
        var names = new java.util.HashSet<String>();
        tools.forEach(t -> names.add(t.get("name").asText()));
        for (String n : new String[] {"describe", "get_params", "set_value", "run_action", "set_animation",
                "remove_animation", "add_trigger", "edit_trigger", "remove_trigger", "screenshot", "audio_state",
                "events", "guide", "wait_for", "preview", "contact_sheet", "palette_colours"}) {
            assertTrue(names.contains(n), "missing tool " + n);
        }
    }

    @Test
    void setValueAndRunAction() throws Exception {
        JsonNode r = call("set_value", Map.of("path", "Amplitude", "value", 7.5));
        assertFalse(r.path("isError").asBoolean(), r.toString());
        assertEquals(7.5, amplitude.value, 1e-9);

        call("run_action", Map.of("path", "Ping"));
        assertTrue(pinged.get());
    }

    @Test
    void errorsMatchTheRestApi() throws Exception {
        JsonNode missing = call("set_value", Map.of("path", "Nope", "value", 1));
        assertTrue(missing.get("isError").asBoolean());
        assertEquals("not_found", textOf(missing).get("error").asText());
        assertEquals(404, textOf(missing).get("status").asInt());

        JsonNode range = call("set_value", Map.of("path", "Amplitude", "value", 99));
        assertEquals("value_out_of_range", textOf(range).get("error").asText());

        JsonNode notAnimatable = call("set_animation", Map.of("path", "Quote", "script", "0.5"));
        assertEquals("not_animatable", textOf(notAnimatable).get("error").asText());

        // The same request over REST gives the same code.
        HttpResponse<String> rest = http.send(HttpRequest.newBuilder(URI.create(base + "/api/v1/params/Quote/animation"))
                .header("Authorization", "Bearer " + TOKEN)
                .POST(HttpRequest.BodyPublishers.ofString("{\"script\":\"0.5\"}")).build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(400, rest.statusCode());
        assertEquals("not_animatable", mapper.readTree(rest.body()).get("error").asText());
    }

    @Test
    void animationAndTriggerLifecycle() throws Exception {
        JsonNode created = call("set_animation", Map.of("path", "Amplitude", "script", "sine(0.05)"));
        assertEquals("sine(0.05)", textOf(created).at("/animation/script").asText());
        JsonNode edited = call("set_animation", Map.of("path", "Amplitude", "script", "0.25"));
        assertEquals("0.25", textOf(edited).at("/animation/script").asText());
        assertFalse(call("remove_animation", Map.of("path", "Amplitude")).path("isError").asBoolean());

        JsonNode trigger = call("add_trigger", Map.of("path", "Ping", "condition", "kick() > 0.7"));
        String name = textOf(trigger).get("trigger").asText();
        JsonNode edit = call("edit_trigger", Map.of("path", "Ping", "name", name, "cooldown", 2));
        assertFalse(edit.path("isError").asBoolean(), edit.toString());
        assertEquals(2.0, textOf(edit).at("/triggers/0/cooldown").asDouble(), 1e-9);
        assertFalse(call("remove_trigger", Map.of("path", "Ping", "name", name)).path("isError").asBoolean());
        assertEquals("not_found", textOf(call("remove_trigger", Map.of("path", "Ping", "name", name)))
                .get("error").asText());
    }

    @Test
    void eventsRecordChangesFromBothSources() throws Exception {
        call("set_value", Map.of("path", "Amplitude", "value", 3));
        http.send(HttpRequest.newBuilder(URI.create(base + "/api/v1/params/Amplitude"))
                .header("Authorization", "Bearer " + TOKEN)
                .method("PATCH", HttpRequest.BodyPublishers.ofString("{\"value\":4}")).build(),
                HttpResponse.BodyHandlers.ofString());

        JsonNode page = textOf(call("events", Map.of()));
        JsonNode events = page.get("events");
        assertEquals(2, events.size());
        assertEquals("mcp", events.get(0).get("source").asText());
        assertEquals("rest", events.get(1).get("source").asText());
        assertEquals("set_value", events.get(1).get("op").asText());
        long next = page.get("next").asLong();

        call("run_action", Map.of("path", "Ping"));
        JsonNode after = textOf(call("events", Map.of("since", next)));
        assertEquals(1, after.get("events").size());
        assertEquals("run_action", after.at("/events/0/op").asText());
        assertEquals(0, after.get("missed").asLong());
    }

    @Test
    void describeFiltersToASubtree() throws Exception {
        JsonNode doc = textOf(call("describe", Map.of("path", "Amplitude")));
        assertEquals(1, doc.get("entries").size());
        assertEquals("Amplitude", doc.at("/entries/0/path").asText());
    }

    @Test
    void screenshotReturnsAnImageWithTimeAndAudio() throws Exception {
        JsonNode r = call("screenshot", Map.of("size", 64, "format", "png"));
        JsonNode image = r.get("content").get(0);
        assertEquals("image", image.get("type").asText());
        assertEquals("image/png", image.get("mimeType").asText());
        BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(Base64.getDecoder().decode(image.get("data").asText())));
        assertEquals(64, decoded.getWidth());
        assertEquals(Color.RED.getRGB(), decoded.getRGB(0, 0));
        JsonNode meta = textOf(r);
        assertEquals(1.5, meta.get("t").asDouble(), 1e-9);
        assertEquals(120.0, meta.at("/audio/bpm").asDouble(), 1e-9);

        JsonNode jpeg = call("screenshot", Map.of());
        assertEquals("image/jpeg", jpeg.at("/content/0/mimeType").asText());
        assertEquals(McpTools.DEFAULT_SCREENSHOT_SIZE, textOf(jpeg).get("width").asInt());

        assertTrue(call("screenshot", Map.of("size", 4096)).get("isError").asBoolean());
    }
}
