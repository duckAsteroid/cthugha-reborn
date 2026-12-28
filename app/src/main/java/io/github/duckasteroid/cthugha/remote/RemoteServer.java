package io.github.duckasteroid.cthugha.remote;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.asteroid.duck.opengl.util.keys.KeyRegistry;
import io.github.duckasteroid.cthugha.reference.ParamReference;
import io.javalin.Javalin;
import io.javalin.http.Context;
import io.javalin.http.HttpResponseException;
import io.javalin.http.staticfiles.Location;
import io.javalin.http.sse.SseClient;
import org.eclipse.jetty.util.thread.QueuedThreadPool;
import io.github.duckasteroid.cthugha.binding.BindingSystem;
import io.github.duckasteroid.cthugha.eventlog.EventLog;
import io.github.duckasteroid.cthugha.img.ImageEntry;
import io.github.duckasteroid.cthugha.mcp.AgentServices;
import io.github.duckasteroid.cthugha.mcp.McpEndpoint;
import io.github.duckasteroid.cthugha.mcp.McpTools;
import io.github.duckasteroid.cthugha.mcp.Previews;
import org.eclipse.jetty.servlet.ServletHolder;
import io.github.duckasteroid.cthugha.img.ImageLibrary;
import io.github.duckasteroid.cthugha.img.RandomImageSource;
import io.github.duckasteroid.cthugha.map.MapFileReader;
import io.github.duckasteroid.cthugha.video.VideoEntry;
import io.github.duckasteroid.cthugha.video.VideoLibrary;
import io.github.duckasteroid.cthugha.params.ParamNode;
import io.github.duckasteroid.cthugha.params.AbstractValue;
import io.github.duckasteroid.cthugha.params.action.ActionContext;
import io.github.duckasteroid.cthugha.params.action.Invoker;
import io.github.duckasteroid.cthugha.params.Node;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;

public class RemoteServer {

    private static final Logger LOG = LoggerFactory.getLogger(RemoteServer.class);
    private static final String API_PARAMS_PREFIX = "/api/v1/params/";

    private final Node paramRoot;
    private final BindingSystem bindings;
    private final TokenStore tokenStore;
    private final RemoteEventBroadcaster broadcaster;
    private final RemoteConfig config;
    private final ActionContext actionContext;
    private final ParamSerializer serializer;
    private final ObjectMapper mapper;
    private final BooleanSupplier libraryManagerEnabled;

    private Javalin app;
    private volatile EventLog eventLog;
    private volatile AgentServices agentServices;
    private ParamOperations ops;
    private McpEndpoint mcp;
    private volatile Runnable onFirstAuth;
    private volatile KeyRegistry keys;
    private final AtomicBoolean firstAuthFired = new AtomicBoolean(false);
    private final RandomImageSource imageSource = new RandomImageSource(Paths.get("images"));
    private final ImageLibrary imageLibrary = new ImageLibrary(Paths.get("images"), imageSource);
    private final MapFileReader mapReader = new MapFileReader(Paths.get("maps"));
    private final VideoLibrary videoLibrary = new VideoLibrary(Paths.get("videos"));
    private static final int THUMBNAIL_MAX_DIM = Previews.THUMBNAIL_MAX_DIM;

    public RemoteServer(Node paramRoot, BindingSystem bindings, TokenStore tokenStore,
                        RemoteEventBroadcaster broadcaster, RemoteConfig config,
                        ActionContext actionContext, BooleanSupplier libraryManagerEnabled) {
        this.paramRoot = paramRoot;
        this.bindings = bindings;
        this.tokenStore = tokenStore;
        this.broadcaster = broadcaster;
        this.config = config;
        this.actionContext = actionContext;
        this.serializer = new ParamSerializer(bindings);
        this.mapper = serializer.getMapper();
        this.libraryManagerEnabled = libraryManagerEnabled;
    }

    public void setOnFirstAuth(Runnable r) {
        this.onFirstAuth = r;
    }

    /**
     * Sets the key registry whose bindings {@code GET /api/v1/reference} reports under each
     * path's {@code keys}; until set, every entry's {@code keys} is empty.
     */
    public void setKeyRegistry(KeyRegistry keys) {
        this.keys = keys;
    }

    /** Sets the log remote changes are written to and the MCP {@code events} tool reads. Call before {@link #start()}. */
    public void setEventLog(EventLog eventLog) {
        this.eventLog = eventLog;
    }

    /** Sets the window services behind the MCP {@code screenshot} and {@code audio_state} tools. Call before {@link #start()}. */
    public void setAgentServices(AgentServices agentServices) {
        this.agentServices = agentServices;
    }

    public void start() {
        Runnable treeChanged = () -> broadcaster.broadcastAll("treeChanged", "{}");
        ops = new ParamOperations(paramRoot, bindings, actionContext, treeChanged, eventLog, "rest");
        if (config.mcp) {
            ParamOperations mcpOps = new ParamOperations(paramRoot, bindings, actionContext, treeChanged, eventLog, "mcp");
            Previews previews = new Previews(Paths.get("maps"), mapReader, imageSource, videoLibrary);
            McpTools tools = new McpTools(paramRoot, bindings, mcpOps, serializer, () -> keys, eventLog, agentServices, previews);
            mcp = new McpEndpoint(tools, tokenStore, mapper, "1.0");
        }
        app = Javalin.create(cfg -> {
            if (config.ui) {
                cfg.staticFiles.add("/remote", Location.CLASSPATH);
                cfg.spaRoot.addFile("/", "/remote/index.html", Location.CLASSPATH);
            }
            if (mcp != null) {
                // Its own servlet beside Javalin's (mapped to /*): the exact /mcp mapping takes precedence.
                cfg.jetty.modifyServletContextHandler(handler ->
                        handler.addServlet(new ServletHolder(mcp.servlet()), McpEndpoint.PATH));
            }
            cfg.showJavalinBanner = false;
            // Jetty defaults (min=8, max=250) are far too generous for 1-2 clients.
            QueuedThreadPool pool = new QueuedThreadPool(
                    config.maxJettyThreads, config.minJettyThreads, 60_000);
            pool.setName("jetty");
            cfg.jetty.threadPool = pool;
        });

        app.before(this::authFilter);

        app.get("/api/v1/info", ctx ->
                ctx.json(Map.of("version", "1.0", "libraryManagerEnabled", libraryManagerEnabled.getAsBoolean())));

        app.get("/api/v1/maps/preview/*", ctx -> {
            String name = ctx.path().substring("/api/v1/maps/preview/".length());
            Path file = Paths.get("maps", name + ".MAP.png");
            Path mapFile = Paths.get("maps", name + ".MAP");
            boolean sourceExists = Files.exists(mapFile);
            if (!Files.exists(file)) {
                if (!sourceExists) {
                    ctx.status(404);
                    return;
                }
                try {
                    mapReader.writePreview(mapFile);
                } catch (IOException e) {
                    LOG.warn("Failed to generate preview for {}", mapFile, e);
                    ctx.status(404);
                    return;
                }
            } else if (sourceExists) {
                // Preview exists and its source is available — regenerate it if the source has
                // since changed. This is what makes eagerly resyncing every preview at startup
                // unnecessary: staleness is caught lazily, the first time a preview is requested.
                try {
                    if (!mapReader.previewMatches(mapFile)) {
                        mapReader.writePreview(mapFile);
                    }
                } catch (IOException e) {
                    LOG.warn("Failed to refresh stale preview for {}", mapFile, e);
                    // fall through and serve the existing (possibly stale) file
                }
            }
            if (notModified(ctx, file)) return;
            setCacheHeaders(ctx, file);
            ctx.contentType("image/png");
            ctx.result(Files.newInputStream(file));
        });

        app.get("/api/v1/maps", ctx -> {
            List<String> names = mapReader.paletteFiles().stream()
                    .map(RemoteServer::mapDisplayName)
                    .sorted()
                    .collect(Collectors.toList());
            ctx.json(names);
        });

        app.post("/api/v1/maps/*", ctx -> {
            String name = URLDecoder.decode(ctx.path().substring("/api/v1/maps/".length()), StandardCharsets.UTF_8);
            JsonNode body = mapper.readTree(ctx.body());
            if (!body.has("colors") || !body.get("colors").isArray() || body.get("colors").isEmpty()) {
                ctx.status(400).json(Map.of("error", "missing_colors"));
                return;
            }
            int[] colors = new int[body.get("colors").size()];
            int i = 0;
            for (JsonNode c : body.get("colors")) {
                try {
                    colors[i++] = parseHexColor(c.asText());
                } catch (NumberFormatException e) {
                    ctx.status(400).json(Map.of("error", "invalid_color"));
                    return;
                }
            }
            try {
                Path written = mapReader.write(name, colors);
                mapReader.writePreview(written);
                ctx.json(Map.of("name", name, "size", colors.length));
            } catch (IllegalArgumentException e) {
                ctx.status(400).json(Map.of("error", "invalid_name"));
            }
        });

        app.get("/api/v1/images/preview/*", ctx -> {
            String name = ctx.path().substring("/api/v1/images/preview/".length());
            Optional<Path> file = imageSource.findByDisplayName(name);
            if (file.isEmpty()) {
                ctx.status(404);
                return;
            }
            if (notModified(ctx, file.get())) return;
            setCacheHeaders(ctx, file.get());
            ctx.contentType("image/png");
            ctx.result(imageSource.loadThumbnail(file.get(), THUMBNAIL_MAX_DIM));
        });

        app.get("/api/v1/images", ctx -> ctx.json(imageLibrary.entries()));

        app.patch("/api/v1/images/*", ctx -> {
            String rest = URLDecoder.decode(ctx.path().substring("/api/v1/images/".length()), StandardCharsets.UTF_8);
            if (rest.endsWith("/rename")) {
                handleRenameImage(ctx, rest.substring(0, rest.length() - "/rename".length()));
            } else {
                handleUpdateImageMetadata(ctx, rest);
            }
        });

        app.get("/api/v1/videos/preview/*", ctx -> {
            String name = ctx.path().substring("/api/v1/videos/preview/".length());
            Optional<VideoEntry> entry = videoLibrary.findByFile(name);
            if (entry.isEmpty()) {
                ctx.status(404);
                return;
            }
            Path thumb;
            try {
                thumb = videoLibrary.thumbnailFile(entry.get(), THUMBNAIL_MAX_DIM);
            } catch (IOException e) {
                LOG.warn("Failed to generate video thumbnail for {}", name, e);
                ctx.status(404);
                return;
            }
            if (notModified(ctx, thumb)) return;
            setCacheHeaders(ctx, thumb);
            ctx.contentType("image/png");
            ctx.result(Files.newInputStream(thumb));
        });

        app.get("/api/v1/videos", ctx -> ctx.json(videoLibrary.entries()));

        // Full video bytes for the chapter-editing scrubber (unlike /preview/*, this stays behind
        // auth — authFilter's existing ?token= query-param fallback covers <video src> not being
        // able to set an Authorization header, same as it already does for SSE).
        app.get("/api/v1/videos/stream/*", ctx -> {
            String name = URLDecoder.decode(ctx.path().substring("/api/v1/videos/stream/".length()), StandardCharsets.UTF_8);
            Optional<VideoEntry> entry = videoLibrary.findByFile(name);
            if (entry.isEmpty()) {
                ctx.status(404);
                return;
            }
            Path videoPath = videoLibrary.pathOf(entry.get());
            ctx.writeSeekableStream(Files.newInputStream(videoPath), videoContentType(videoPath), Files.size(videoPath));
        });

        app.patch("/api/v1/videos/*", ctx -> {
            String rest = URLDecoder.decode(ctx.path().substring("/api/v1/videos/".length()), StandardCharsets.UTF_8);
            Optional<String[]> chapter = splitChapterPath(rest);
            if (chapter.isPresent()) {
                handlePatchChapter(ctx, chapter.get()[0], chapter.get()[1]);
            } else if (rest.endsWith("/rename")) {
                handleRenameVideo(ctx, rest.substring(0, rest.length() - "/rename".length()));
            } else {
                handleUpdateVideoMetadata(ctx, rest);
            }
        });

        app.post("/api/v1/videos/*", ctx -> {
            String rest = URLDecoder.decode(ctx.path().substring("/api/v1/videos/".length()), StandardCharsets.UTF_8);
            if (!rest.endsWith("/chapters")) {
                ctx.status(400).json(Map.of("error", "unknown_action"));
                return;
            }
            handleCreateChapter(ctx, rest.substring(0, rest.length() - "/chapters".length()));
        });

        app.delete("/api/v1/videos/*", ctx -> {
            String rest = URLDecoder.decode(ctx.path().substring("/api/v1/videos/".length()), StandardCharsets.UTF_8);
            Optional<String[]> chapter = splitChapterPath(rest);
            if (chapter.isEmpty()) {
                ctx.status(400).json(Map.of("error", "unknown_action"));
                return;
            }
            handleDeleteChapter(ctx, chapter.get()[0], chapter.get()[1]);
        });

        // The parameter reference (paths, contracts, templates); ?live=true adds live state.
        app.get("/api/v1/reference", ctx -> {
            boolean live = "true".equalsIgnoreCase(ctx.queryParam("live"));
            ParamReference reference = new ParamReference(paramRoot, bindings, keys);
            ctx.json(reference.build(live).toString());
        });

        app.get("/api/v1/params", ctx ->
                ctx.json(serializer.serialize(paramRoot).toString()));

        app.get("/api/v1/params/*", ctx -> {
            String nodePath = extractNodePath(ctx);
            Optional<Node> nodeOpt = findNode(nodePath);
            if (nodeOpt.isEmpty()) {
                ctx.status(404).json(Map.of("error", "not_found"));
                return;
            }
            ctx.json(serializer.serialize(nodeOpt.get()).toString());
        });

        app.patch("/api/v1/params/*", ctx -> {
            String fullPath = extractNodePath(ctx);
            if (fullPath.endsWith("/animation")) {
                String nodePath = fullPath.substring(0, fullPath.length() - "/animation".length());
                JsonNode body = mapper.readTree(ctx.body());
                respond(ctx, ops.editAnimation(nodePath, text(body, "script"), bool(body, "enabled")));
                return;
            }
            Optional<String[]> trigger = splitTriggerPath(fullPath);
            if (trigger.isPresent()) {
                JsonNode body = mapper.readTree(ctx.body());
                respond(ctx, ops.editTrigger(trigger.get()[0], trigger.get()[1], text(body, "condition"),
                        number(body, "cooldown"), text(body, "value"), bool(body, "enabled")));
                return;
            }
            JsonNode body = mapper.readTree(ctx.body());
            respond(ctx, ops.setValue(fullPath, text(body, "value")));
        });

        app.post("/api/v1/params/*", ctx -> {
            String fullPath = extractNodePath(ctx);
            if (fullPath.endsWith("/animation")) {
                String nodePath = fullPath.substring(0, fullPath.length() - "/animation".length());
                JsonNode body = mapper.readTree(ctx.body());
                respond(ctx, ops.createAnimation(nodePath, text(body, "script")));
                return;
            }
            if (fullPath.endsWith("/triggers")) {
                String nodePath = fullPath.substring(0, fullPath.length() - "/triggers".length());
                JsonNode body = mapper.readTree(ctx.body());
                respond(ctx, ops.createTrigger(nodePath, text(body, "condition"), number(body, "cooldown"),
                        text(body, "value")));
                return;
            }
            if (fullPath.endsWith("/execute")) {
                String client = Invoker.clientName(ctx.header(Invoker.CLIENT_HEADER), ctx.userAgent());
                ParamOperations.Result r = ops.runAction(fullPath.substring(0, fullPath.length() - "/execute".length()), client, null);
                if (r.isOk()) ctx.json("{}"); else respond(ctx, r);
                return;
            }
            if (!fullPath.endsWith("/randomise")) {
                ctx.status(400).json(Map.of("error", "unknown_action"));
                return;
            }
            ParamOperations.Result r = ops.randomise(fullPath.substring(0, fullPath.length() - "/randomise".length()));
            if (r.isOk() && !(r.node() instanceof AbstractValue)) ctx.json("{}"); else respond(ctx, r);
        });

        app.delete("/api/v1/params/*", ctx -> {
            String fullPath = extractNodePath(ctx);
            if (fullPath.endsWith("/animation")) {
                respond(ctx, ops.removeAnimation(fullPath.substring(0, fullPath.length() - "/animation".length())));
                return;
            }
            Optional<String[]> trigger = splitTriggerPath(fullPath);
            if (trigger.isPresent()) {
                respond(ctx, ops.removeTrigger(trigger.get()[0], trigger.get()[1]));
                return;
            }
            ctx.status(400).json(Map.of("error", "unknown_action"));
        });

        app.sse("/api/v1/events", client -> {
            List<String> pathParams = client.ctx().queryParams("path");
            List<ParamNode> nodes;
            if (pathParams.isEmpty()) {
                // No filter: subscribe to the entire tree
                nodes = paramRoot instanceof ParamNode an ? List.of(an) : List.of();
            } else {
                nodes = pathParams.stream()
                        .map(this::findNode)
                        .filter(Optional::isPresent)
                        .map(Optional::get)
                        .filter(n -> n instanceof ParamNode)
                        .map(n -> (ParamNode) n)
                        .collect(Collectors.toList());
            }
            broadcaster.register(client, nodes);
            client.onClose(() -> broadcaster.unregister(client));
            client.keepAlive();
        });

        broadcaster.startFlushing(config.animationBroadcastIntervalMs);
        app.start(config.port);
        LOG.info("Remote server started on port {}", app.port());
    }

    public void stop() {
        broadcaster.stopFlushing();
        if (app != null) {
            app.stop();
        }
        if (mcp != null) {
            mcp.close();
        }
    }

    /** The port actually bound by the server (resolves {@code config.port == 0} to the ephemeral port picked by the OS). */
    public int port() {
        return app.port();
    }

    /** Resets the first-auth latch so the next QR scan triggers the onFirstAuth callback again. */
    public void resetFirstAuth() {
        firstAuthFired.set(false);
    }

    private void authFilter(Context ctx) {
        String path = ctx.path();
        // Only API paths require auth; static files and SPA root are public.
        if (!path.startsWith("/api/") || path.equals("/api/v1/info")
                || path.startsWith("/api/v1/maps/preview/") || path.startsWith("/api/v1/images/preview/")
                || path.startsWith("/api/v1/videos/preview/")) {
            return;
        }
        String auth = ctx.header("Authorization");
        String token = (auth != null && auth.startsWith("Bearer ")) ? auth.substring(7) : null;
        // Fall back to ?token= query param (required for SSE: EventSource can't set headers)
        if (token == null) {
            token = ctx.queryParam("token");
        }
        if (!tokenStore.validate(token)) {
            ctx.status(401).contentType("application/json").result("{\"error\":\"invalid_token\"}");
            throw new HttpResponseException(401, "invalid_token", Collections.emptyMap());
        }
        if (isLibraryManagerOnlyRoute(ctx) && !libraryManagerEnabled.getAsBoolean()) {
            ctx.status(403).contentType("application/json").result("{\"error\":\"library_manager_disabled\"}");
            throw new HttpResponseException(403, "library_manager_disabled", Collections.emptyMap());
        }
        if (firstAuthFired.compareAndSet(false, true)) {
            Runnable r = onFirstAuth;
            if (r != null) r.run();
        }
    }

    /**
     * Routes that only the Library Manager UI needs: mutating the maps/images/videos libraries,
     * plus the full-video byte stream used by its chapter-editing scrubber. Read-only browsing
     * (GET maps/images/videos and their preview thumbnails) is shared with the main remote UI's
     * pickers and stays available even when the Library Manager itself is disabled.
     */
    private boolean isLibraryManagerOnlyRoute(Context ctx) {
        String method = ctx.method().name();
        String path = ctx.path();
        if (path.startsWith("/api/v1/videos/stream/")) return true;
        if (path.startsWith("/api/v1/maps/") && method.equals("POST")) return true;
        if (path.startsWith("/api/v1/images/") && method.equals("PATCH")) return true;
        if (path.startsWith("/api/v1/videos/")
                && (method.equals("PATCH") || method.equals("POST") || method.equals("DELETE"))) return true;
        return false;
    }

    /**
     * Sets Cache-Control/ETag headers so browsers can skip re-fetching preview images that
     * haven't changed on disk (the remote UI's image/map grids otherwise re-request every
     * thumbnail on each visit).
     */
    private void setCacheHeaders(Context ctx, Path file) throws IOException {
        ctx.header("Cache-Control", "public, max-age=604800");
        ctx.header("ETag", etagFor(file));
    }

    /** Returns true (and writes a 304 response) if the client's cached copy is still fresh. */
    private boolean notModified(Context ctx, Path file) throws IOException {
        String etag = etagFor(file);
        String ifNoneMatch = ctx.header("If-None-Match");
        if (etag.equals(ifNoneMatch)) {
            ctx.header("Cache-Control", "public, max-age=604800");
            ctx.header("ETag", etag);
            ctx.status(304);
            return true;
        }
        return false;
    }

    private String etagFor(Path file) throws IOException {
        return "\"" + Files.getLastModifiedTime(file).toMillis() + "-" + Files.size(file) + "\"";
    }

    private String extractNodePath(Context ctx) {
        String path = URLDecoder.decode(ctx.path(), StandardCharsets.UTF_8);
        if (path.startsWith(API_PARAMS_PREFIX)) {
            return path.substring(API_PARAMS_PREFIX.length());
        }
        return "";
    }

    private Optional<Node> findNode(String nodePath) {
        if (nodePath.isEmpty()) return Optional.of(paramRoot);
        return paramRoot.getChild(nodePath.split("/"));
    }

    /**
     * Splits a request path ending in {@code .../triggers} or {@code .../triggers/{name}} into
     * {@code {nodePath, name}} (name empty for the bare {@code /triggers} form). Empty if the
     * path doesn't contain a {@code /triggers} segment at all.
     */
    private Optional<String[]> splitTriggerPath(String fullPath) {
        int idx = fullPath.indexOf("/triggers");
        if (idx < 0) return Optional.empty();
        String nodePath = fullPath.substring(0, idx);
        String rest = fullPath.substring(idx + "/triggers".length());
        if (rest.isEmpty()) return Optional.of(new String[] {nodePath, ""});
        if (!rest.startsWith("/") || rest.length() == 1) return Optional.empty();
        return Optional.of(new String[] {nodePath, rest.substring(1)});
    }

    /** Writes an operation's result: the serialised node plus extras, or its status and error code. */
    private void respond(Context ctx, ParamOperations.Result r) {
        if (!r.isOk()) {
            ctx.status(r.status()).json(Map.of("error", r.error()));
            return;
        }
        ObjectNode response = serializer.serialize(r.node());
        r.extras().forEach((k, v) -> response.putPOJO(k, v));
        ctx.json(response.toString());
    }

    private static String text(JsonNode body, String field) {
        return body.has(field) ? body.get(field).asText() : null;
    }

    private static Double number(JsonNode body, String field) {
        return body.has(field) ? body.get(field).asDouble() : null;
    }

    private static Boolean bool(JsonNode body, String field) {
        return body.has(field) ? body.get(field).asBoolean() : null;
    }

    private void handleUpdateVideoMetadata(Context ctx, String file) throws IOException {
        Optional<VideoEntry> existingOpt = videoLibrary.findByFile(file);
        if (existingOpt.isEmpty()) {
            ctx.status(404).json(Map.of("error", "not_found"));
            return;
        }
        VideoEntry existing = existingOpt.get();
        JsonNode body = mapper.readTree(ctx.body());
        String title = body.has("title") ? body.get("title").asText() : existing.title();
        String source = body.has("source") ? body.get("source").asText() : existing.source();
        String license = body.has("license") ? body.get("license").asText() : existing.license();
        List<String> tags = existing.tags();
        if (body.has("tags") && body.get("tags").isArray()) {
            tags = new ArrayList<>();
            for (JsonNode t : body.get("tags")) tags.add(t.asText());
        }
        String defaultChapter = existing.defaultChapter();
        if (body.has("defaultChapter")) {
            defaultChapter = body.get("defaultChapter").isNull() ? null : body.get("defaultChapter").asText();
        }
        VideoEntry updated = videoLibrary.updateMetadata(file, title, tags, source, license, defaultChapter);
        ctx.json(updated);
    }

    private void handleRenameVideo(Context ctx, String file) throws IOException {
        if (videoLibrary.findByFile(file).isEmpty()) {
            ctx.status(404).json(Map.of("error", "not_found"));
            return;
        }
        JsonNode body = mapper.readTree(ctx.body());
        if (!body.has("file") || body.get("file").asText().isBlank()) {
            ctx.status(400).json(Map.of("error", "missing_file"));
            return;
        }
        try {
            VideoEntry updated = videoLibrary.rename(file, body.get("file").asText());
            ctx.json(updated);
        } catch (FileAlreadyExistsException e) {
            ctx.status(409).json(Map.of("error", "file_exists"));
        } catch (IllegalArgumentException e) {
            ctx.status(400).json(Map.of("error", "invalid_filename"));
        }
    }

    /**
     * Splits a request path ending in {@code {file}/chapters} or {@code {file}/chapters/{name}}
     * into {@code {file, name}} (name empty for the bare {@code /chapters} form). Empty if the
     * path doesn't contain a {@code /chapters} segment at all.
     */
    private Optional<String[]> splitChapterPath(String rest) {
        int idx = rest.indexOf("/chapters");
        if (idx < 0) return Optional.empty();
        String file = rest.substring(0, idx);
        String tail = rest.substring(idx + "/chapters".length());
        if (tail.isEmpty() || !tail.startsWith("/") || tail.length() == 1) return Optional.empty();
        return Optional.of(new String[] {file, tail.substring(1)});
    }

    private void handleCreateChapter(Context ctx, String file) throws IOException {
        if (videoLibrary.findByFile(file).isEmpty()) {
            ctx.status(404).json(Map.of("error", "not_found"));
            return;
        }
        JsonNode body = mapper.readTree(ctx.body());
        if (!body.has("name") || body.get("name").asText().isBlank() || !body.has("start") || !body.has("end")) {
            ctx.status(400).json(Map.of("error", "missing_fields"));
            return;
        }
        try {
            VideoEntry updated = videoLibrary.addChapter(file, body.get("name").asText(),
                    body.get("start").asDouble(), body.get("end").asDouble());
            ctx.json(updated);
        } catch (IllegalStateException e) {
            ctx.status(409).json(Map.of("error", "chapter_exists"));
        }
    }

    private void handlePatchChapter(Context ctx, String file, String name) throws IOException {
        if (videoLibrary.findByFile(file).isEmpty()) {
            ctx.status(404).json(Map.of("error", "not_found"));
            return;
        }
        JsonNode body = mapper.readTree(ctx.body());
        String newName = body.has("name") ? body.get("name").asText() : null;
        Double start = body.has("start") ? body.get("start").asDouble() : null;
        Double end = body.has("end") ? body.get("end").asDouble() : null;
        try {
            VideoEntry updated = videoLibrary.updateChapter(file, name, newName, start, end);
            ctx.json(updated);
        } catch (NoSuchElementException e) {
            ctx.status(404).json(Map.of("error", "chapter_not_found"));
        }
    }

    private void handleDeleteChapter(Context ctx, String file, String name) throws IOException {
        if (videoLibrary.findByFile(file).isEmpty()) {
            ctx.status(404).json(Map.of("error", "not_found"));
            return;
        }
        try {
            VideoEntry updated = videoLibrary.deleteChapter(file, name);
            ctx.json(updated);
        } catch (NoSuchElementException e) {
            ctx.status(404).json(Map.of("error", "chapter_not_found"));
        }
    }

    private static String mapDisplayName(Path path) {
        String fn = path.getFileName().toString().toUpperCase();
        return fn.endsWith(".MAP") ? fn.substring(0, fn.length() - 4) : fn;
    }

    /** Parses a {@code "#rrggbb"} or {@code "rrggbb"} string into a packed {@code 0xRRGGBB} int. */
    private static int parseHexColor(String hex) {
        String stripped = hex.startsWith("#") ? hex.substring(1) : hex;
        if (stripped.length() != 6) {
            throw new NumberFormatException("Expected a 6-digit hex colour: " + hex);
        }
        return Integer.parseInt(stripped, 16);
    }

    private static String videoContentType(Path videoPath) {
        String name = videoPath.getFileName().toString().toLowerCase();
        if (name.endsWith(".mp4") || name.endsWith(".m4v")) return "video/mp4";
        if (name.endsWith(".ogv")) return "video/ogg";
        if (name.endsWith(".webm")) return "video/webm";
        return "application/octet-stream";
    }

    private void handleUpdateImageMetadata(Context ctx, String file) throws IOException {
        Optional<ImageEntry> existingOpt = imageLibrary.findByFile(file);
        if (existingOpt.isEmpty()) {
            ctx.status(404).json(Map.of("error", "not_found"));
            return;
        }
        ImageEntry existing = existingOpt.get();
        JsonNode body = mapper.readTree(ctx.body());
        String title = body.has("title") ? body.get("title").asText() : existing.title();
        String source = body.has("source") ? body.get("source").asText() : existing.source();
        String license = body.has("license") ? body.get("license").asText() : existing.license();
        List<String> tags = existing.tags();
        if (body.has("tags") && body.get("tags").isArray()) {
            tags = new ArrayList<>();
            for (JsonNode t : body.get("tags")) tags.add(t.asText());
        }
        ImageEntry updated = imageLibrary.updateMetadata(file, title, tags, source, license);
        ctx.json(updated);
    }

    private void handleRenameImage(Context ctx, String file) throws IOException {
        if (imageLibrary.findByFile(file).isEmpty()) {
            ctx.status(404).json(Map.of("error", "not_found"));
            return;
        }
        JsonNode body = mapper.readTree(ctx.body());
        if (!body.has("file") || body.get("file").asText().isBlank()) {
            ctx.status(400).json(Map.of("error", "missing_file"));
            return;
        }
        try {
            ImageEntry updated = imageLibrary.rename(file, body.get("file").asText());
            ctx.json(updated);
        } catch (FileAlreadyExistsException e) {
            ctx.status(409).json(Map.of("error", "file_exists"));
        } catch (IllegalArgumentException e) {
            ctx.status(400).json(Map.of("error", "invalid_filename"));
        }
    }
}
