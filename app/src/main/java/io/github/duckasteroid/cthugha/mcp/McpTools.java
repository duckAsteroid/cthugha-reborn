package io.github.duckasteroid.cthugha.mcp;

import com.asteroid.duck.opengl.util.keys.KeyRegistry;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.github.duckasteroid.cthugha.binding.BindingSystem;
import io.github.duckasteroid.cthugha.eventlog.EventLog;
import io.github.duckasteroid.cthugha.map.PaletteMap;
import io.github.duckasteroid.cthugha.params.Node;
import io.github.duckasteroid.cthugha.params.values.EnumParameter;
import io.github.duckasteroid.cthugha.reference.ParamReference;
import io.github.duckasteroid.cthugha.remote.ParamOperations;
import io.github.duckasteroid.cthugha.remote.ParamSerializer;
import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.server.McpStatelessServerFeatures;
import io.modelcontextprotocol.server.McpStatelessServerFeatures.SyncToolSpecification;
import io.modelcontextprotocol.spec.McpSchema;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.NoSuchFileException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BiFunction;
import java.util.function.Supplier;

/**
 * The MCP tools: a small fixed set addressed by parameter path, rather than one tool per node.
 *
 * <p>Tree tools — {@code describe}, {@code get_params}, {@code set_value}, {@code run_action},
 * {@code set_animation}, {@code remove_animation}, {@code add_trigger}, {@code edit_trigger},
 * {@code remove_trigger} — go through {@link ParamOperations}, the same code as the REST API, so
 * they validate the same way and fail with the same error codes ({@code not_found},
 * {@code not_animatable}, …). Observation tools — {@code screenshot}, {@code audio_state},
 * {@code events} — read the running window ({@link AgentServices}) and the {@link EventLog}.</p>
 *
 * <p>Each tool answers with JSON text; a failure sets {@code isError} and answers
 * {@code {"error": code, "status": httpStatus}}.</p>
 */
public final class McpTools {

    /** The long edge a screenshot gets when none is asked for. */
    public static final int DEFAULT_SCREENSHOT_SIZE = 512;
    /** The largest long edge a screenshot can be asked for. */
    public static final int MAX_SCREENSHOT_SIZE = 1024;
    static final int DEFAULT_EVENTS_LIMIT = 200;
    private static final float JPEG_QUALITY = 0.85f;
    private static final long CAPTURE_TIMEOUT_SECONDS = 5;
    private static final Logger LOG = LoggerFactory.getLogger(McpTools.class);
    static final int DEFAULT_WAIT_SECONDS = 30;
    static final int MAX_WAIT_SECONDS = 120;
    /** Waits that may run at once: each holds one of the remote server's few Jetty threads. */
    static final int MAX_CONCURRENT_WAITS = 2;
    private static final int WAIT_LIMIT = 50;
    private final java.util.concurrent.Semaphore waits = new java.util.concurrent.Semaphore(MAX_CONCURRENT_WAITS);
    /** Thumbnails on a contact sheet by default (6×4). */
    static final int SHEET_COUNT = 24;
    /** Palette strips on a contact sheet by default. */
    static final int PALETTE_SHEET_COUNT = 32;
    static final int MAX_SHEET_COUNT = 64;
    private static final int SHEET_COLUMNS = 6;
    private static final int SHEET_CELL_W = 160;
    private static final int SHEET_CELL_H = 120;
    private static final int STRIP_LABEL_W = 200;
    private static final int STRIP_W = 512;
    private static final int STRIP_H = 20;
    static final int DEFAULT_SAMPLES = 16;

    private final Node root;
    private final BindingSystem bindings;
    private final ParamOperations ops;
    private final ParamSerializer serializer;
    private final ObjectMapper mapper;
    private final Supplier<KeyRegistry> keys;
    private final EventLog eventLog;
    private final AgentServices services;
    private final Previews previews;

    /**
     * @param keys     the key registry for {@code describe}'s key bindings (may supply null)
     * @param eventLog the log {@code events} reads; null answers an error
     * @param services the window, for {@code screenshot} and {@code audio_state}; null answers an error
     * @param previews the libraries behind {@code preview}, {@code contact_sheet} and
     *                 {@code palette_colours}; null answers an error
     */
    public McpTools(Node root, BindingSystem bindings, ParamOperations ops, ParamSerializer serializer,
                    Supplier<KeyRegistry> keys, EventLog eventLog, AgentServices services, Previews previews) {
        this.root = root;
        this.bindings = bindings;
        this.ops = ops;
        this.serializer = serializer;
        this.mapper = serializer.getMapper();
        this.keys = keys;
        this.eventLog = eventLog;
        this.services = services;
        this.previews = previews;
    }

    /** Every tool with its handler. */
    public List<SyncToolSpecification> specifications() {
        List<SyncToolSpecification> specs = new ArrayList<>();
        specs.add(tool("guide",
                "How Cthugha works and how its parts map to the parameters you control, plus how to run "
                        + "each workflow. Read \"overview\" first. Without a topic, lists the topics.",
                schema(prop("topic", "string", "One of " + String.join(", ", Guide.TOPICS) + ".")),
                this::guide));
        specs.add(tool("describe",
                "The parameter reference: every path in the tree with its type, range, default, options, "
                        + "key bindings and description, plus templates for creating waves, animation packages "
                        + "and tab generators. Start here.",
                schema(prop("path", "string", "Only this subtree, e.g. \"Wave\". Omit for the whole tree."),
                        prop("live", "boolean", "Add each value's live state (value, animation, triggers).")),
                this::describe));
        specs.add(tool("get_params",
                "The live parameter tree, or one subtree, as the remote UI sees it: values, options, "
                        + "animations and triggers.",
                schema(prop("path", "string", "The node to read, e.g. \"Wave/Oscilloscope 1\". Omit for the root.")),
                this::getParams));
        specs.add(tool("set_value",
                "Sets a parameter. Numbers are checked against the range; a boolean is 0/1 (or JSON "
                        + "true/false); an enum is its option index; text is set as given.",
                schema(required("path", "value"),
                        prop("path", "string", "The parameter, e.g. \"Render/Blur/Fade\"."),
                        prop("value", null, "The new value: a number, boolean or string.")),
                (ctx, args) -> result(ops.setValue(str(args, "path"), valueText(args.get("value"))))));
        specs.add(tool("run_action",
                "Runs an action, e.g. \"Images/Flash White\" or, after setting \"Wave/New Type\", \"Wave/New Wave\". "
                        + "Pass agent to say who you are: it is recorded as who ran the action, e.g. on a "
                        + "config saved with \"Configs/Save\".",
                schema(required("path"), prop("path", "string", "The action's path."),
                        prop("agent", "string", "Who is running it, e.g. your model name or role "
                                + "(\"Claude Opus 5.5\").")),
                (ctx, args) -> result(ops.runAction(str(args, "path"), client(ctx), str(args, "agent")))));
        specs.add(tool("set_animation",
                "Drives a numeric parameter with a continuous script evaluated every frame, clamped to 0..1 "
                        + "of its range, e.g. \"sine(0.05)\" or \"music.intensity()\". Creates the animation, "
                        + "or edits the one already there.",
                schema(required("path", "script"),
                        prop("path", "string", "The parameter to animate."),
                        prop("script", "string", "The expression."),
                        prop("enabled", "boolean", "Turn the animation on or off (default on).")),
                this::setAnimation));
        specs.add(tool("remove_animation",
                "Removes the animation on a parameter, giving it back the value it had before.",
                schema(required("path"), prop("path", "string", "The animated parameter.")),
                (ctx, args) -> result(ops.removeAnimation(str(args, "path")))));
        specs.add(tool("add_trigger",
                "Adds a trigger: when the condition turns true it runs the target action, or sets the target "
                        + "parameter to value, no more than once per cooldown. Answers with the trigger's name.",
                schema(required("path", "condition"),
                        prop("path", "string", "The action or parameter to trigger."),
                        prop("condition", "string", "Boolean expression, e.g. \"kick() > 0.7\" or \"music.drop()\"."),
                        prop("cooldown", "number", "Minimum seconds between fires (default 0.15)."),
                        prop("value", null, "For a parameter target: the value to set.")),
                (ctx, args) -> result(ops.createTrigger(str(args, "path"), str(args, "condition"),
                        num(args, "cooldown"), valueText(args.get("value"))))));
        specs.add(tool("edit_trigger",
                "Edits a trigger; fields left out are unchanged.",
                schema(required("path", "name"),
                        prop("path", "string", "The trigger's target path."),
                        prop("name", "string", "The trigger's name, e.g. \"Trigger 2\"."),
                        prop("condition", "string", "New condition."),
                        prop("cooldown", "number", "New cooldown in seconds."),
                        prop("value", null, "New value for a parameter target."),
                        prop("enabled", "boolean", "Turn the trigger on or off.")),
                (ctx, args) -> result(ops.editTrigger(str(args, "path"), str(args, "name"), str(args, "condition"),
                        num(args, "cooldown"), valueText(args.get("value")), bool(args, "enabled")))));
        specs.add(tool("remove_trigger",
                "Removes a trigger.",
                schema(required("path", "name"),
                        prop("path", "string", "The trigger's target path."),
                        prop("name", "string", "The trigger's name.")),
                (ctx, args) -> result(ops.removeTrigger(str(args, "path"), str(args, "name")))));
        specs.add(tool("screenshot",
                "Captures the next displayed frame (overlays included) as an image, with its time t (seconds, "
                        + "the events clock) and the audio_state from that frame.",
                schema(prop("size", "integer", "Long edge in pixels (default " + DEFAULT_SCREENSHOT_SIZE
                                + ", max " + MAX_SCREENSHOT_SIZE + ")."),
                        prop("format", "string", "\"jpeg\" (default) or \"png\".")),
                this::screenshot));
        specs.add(tool("preview",
                "Shows one option of a selector with previews (the palette \"Render/Palette/Map\", the "
                        + "\"Images\" and \"Videos\" selectors; describe lists their paths) without selecting it: "
                        + "a palette's colour strip, an image's thumbnail, or a video's filmstrip (a frame per "
                        + "chapter, or 4 frames through it). Then select it with set_value(path, option).",
                schema(required("path"),
                        prop("path", "string", "The selector's path."),
                        prop("option", "integer", "The option's index, as set_value takes it. Omit for the current one.")),
                this::preview));
        specs.add(tool("contact_sheet",
                "Browses a selector's options in one image: a grid of thumbnails (palettes: stacked colour "
                        + "strips), each labelled with its option index and name. The text lists the indices "
                        + "shown, the total, the next page's from, and the groups (image folders, video themes) "
                        + "with their counts.",
                schema(required("path"),
                        prop("path", "string", "The selector's path."),
                        prop("group", "string", "Only options in this group, e.g. an image folder or a video theme."),
                        prop("from", "integer", "Skip this many options (of those in the group). Default 0."),
                        prop("count", "integer", "Options per sheet: default " + SHEET_COUNT + " ("
                                + PALETTE_SHEET_COUNT + " palettes), max " + MAX_SHEET_COUNT + ".")),
                this::contactSheet));
        specs.add(tool("palette_colours",
                "A palette's colours as index → hex at evenly spaced indices, always including the first "
                        + "(index 0, the background the fade drives pixels toward) and the last. A wave's index "
                        + "picks its entry. Reads the palette without making it active.",
                schema(required("path"),
                        prop("path", "string", "The palette selector's path."),
                        prop("option", "integer", "The palette's index. Omit for the current one."),
                        prop("samples", "integer", "How many entries (default " + DEFAULT_SAMPLES
                                + "); the palette's size gives every entry.")),
                this::paletteColours));
        specs.add(tool("audio_state",
                "The audio analysis now: tempo (bpm, beat phase, kick) and music state (intensity, bass, "
                        + "key, section, last event, …).",
                schema(),
                (ctx, args) -> services == null ? error(503, "unavailable") : json(services.audioState())));
        specs.add(tool("wait_for",
                "Waits until something happens: a music event (drop, breakdown, track change, …), a "
                        + "person's feedback from the phone, a trigger firing, a change, or a binding error. "
                        + "Returns the matching events, next (pass it as since next time so nothing is missed) "
                        + "and audio_state; or timed_out with audio_state. Use it instead of polling events.",
                schema(prop("kinds", "array", "Event kinds to wait for: music, feedback, trigger, change, "
                                + "binding_error. Default: any kind (music only, if types is given)."),
                        prop("types", "array", "Music event types to wait for, e.g. drop, breakdown_start, "
                                + "buildup_start, track_change, section_change, music_start, silence_start."),
                        prop("since", "integer", "Count only events after this sequence number (an earlier "
                                + "answer's next). Default: only new events."),
                        prop("timeout", "number", "Seconds to wait (default " + DEFAULT_WAIT_SECONDS
                                + ", max " + MAX_WAIT_SECONDS + ").")),
                this::waitFor));
        specs.add(tool("events",
                "What happened recently, oldest first: music events, trigger firings, binding errors appearing "
                        + "or clearing, and changes made through the API or MCP. Pass the previous answer's next "
                        + "as since to read on; missed counts entries overwritten before they were read.",
                schema(prop("since", "integer", "Return entries after this sequence number. Omit for the newest."),
                        prop("limit", "integer", "Most entries to return (default " + DEFAULT_EVENTS_LIMIT + ").")),
                this::events));
        return specs;
    }

    // ---------------------------------------------------------------------------------------------
    // Handlers
    // ---------------------------------------------------------------------------------------------

    private CallToolResult describe(Object ctx, Map<String, Object> args) {
        ObjectNode doc = new ParamReference(root, bindings, keys.get()).build(Boolean.TRUE.equals(bool(args, "live")));
        String path = str(args, "path");
        if (path != null && !path.isBlank()) {
            if (ops.find(path).isEmpty()) return error(404, "not_found");
            ArrayNode kept = mapper.createArrayNode();
            for (JsonNode entry : doc.get("entries")) {
                String p = entry.path("path").asText();
                if (p.equals(path) || p.startsWith(path + "/")) kept.add(entry);
            }
            doc.set("entries", kept);
        }
        return text(doc.toString());
    }

    private CallToolResult getParams(Object ctx, Map<String, Object> args) {
        Optional<Node> node = ops.find(Optional.ofNullable(str(args, "path")).orElse(""));
        if (node.isEmpty() || !node.get().isRemoteAllowed()) return error(404, "not_found");
        return text(serializer.serialize(node.get()).toString());
    }

    private CallToolResult setAnimation(Object ctx, Map<String, Object> args) {
        String path = str(args, "path");
        if (path != null && bindings.findContinuousBindingFor(path).isPresent()) {
            return result(ops.editAnimation(path, str(args, "script"), bool(args, "enabled")));
        }
        ParamOperations.Result created = ops.createAnimation(path, str(args, "script"));
        Boolean enabled = bool(args, "enabled");
        if (created.isOk() && enabled != null && !enabled) {
            return result(ops.editAnimation(path, null, false));
        }
        return result(created);
    }

    private CallToolResult screenshot(Object ctx, Map<String, Object> args) {
        if (services == null) return error(503, "unavailable");
        Number sizeArg = (Number) args.get("size");
        int size = sizeArg == null ? DEFAULT_SCREENSHOT_SIZE : sizeArg.intValue();
        if (size < 16 || size > MAX_SCREENSHOT_SIZE) return error(400, "invalid_size");
        String format = Optional.ofNullable(str(args, "format")).orElse("jpeg").toLowerCase();
        if (format.equals("jpg")) format = "jpeg";
        if (!format.equals("jpeg") && !format.equals("png")) return error(400, "invalid_format");
        AgentServices.Capture capture;
        try {
            capture = services.capture(size).get(CAPTURE_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            return error(504, "capture_timeout");
        } catch (ExecutionException e) {
            return error(503, "capture_failed");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return error(503, "capture_failed");
        }
        byte[] bytes;
        try {
            bytes = format.equals("png") ? png(capture.image()) : jpeg(capture.image());
        } catch (IOException e) {
            return error(500, "encode_failed");
        }
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("t", Math.round(capture.t() * 1000) / 1000.0);
        meta.put("width", capture.image().getWidth());
        meta.put("height", capture.image().getHeight());
        meta.put("audio", capture.audio());
        return CallToolResult.builder()
                .addContent(McpSchema.ImageContent.builder(Base64.getEncoder().encodeToString(bytes),
                        "image/" + format).build())
                .addTextContent(write(meta))
                .build();
    }

    private CallToolResult guide(Object ctx, Map<String, Object> args) {
        String topic = str(args, "topic");
        if (topic == null || topic.isBlank()) return json(Map.of("topics", Guide.index()));
        String text = Guide.topic(topic.strip().toLowerCase(Locale.ROOT));
        return text == null ? error(404, "no_such_topic") : text(text);
    }

    private CallToolResult waitFor(Object ctx, Map<String, Object> args) {
        if (eventLog == null) return error(503, "unavailable");
        List<String> kinds = strings(args.get("kinds"));
        List<String> types = strings(args.get("types"));
        if (kinds.isEmpty() && !types.isEmpty()) kinds = List.of("music");
        Double timeoutArg = num(args, "timeout");
        double timeout = timeoutArg == null ? DEFAULT_WAIT_SECONDS : timeoutArg;
        if (timeout < 0 || timeout > MAX_WAIT_SECONDS) return error(400, "invalid_timeout");
        Number since = (Number) args.get("since");
        List<String> k = kinds;
        java.util.function.Predicate<EventLog.Entry> match = e ->
                (k.isEmpty() || k.contains(e.kind()))
                        && (types.isEmpty() || !e.kind().equals("music") || types.contains(String.valueOf(e.fields().get("type"))));
        if (!waits.tryAcquire()) return error(429, "too_many_waits");
        EventLog.Page page;
        try {
            page = eventLog.await(since == null ? null : since.longValue(), match, WAIT_LIMIT, Math.round(timeout * 1000));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return error(503, "interrupted");
        } finally {
            waits.release();
        }
        Map<String, Object> out = new LinkedHashMap<>();
        if (page.events().isEmpty()) out.put("timed_out", true);
        out.put("next", page.next());
        out.put("missed", page.missed());
        out.put("events", page.events().stream().map(EventLog.Entry::toMap).toList());
        if (services != null) out.put("audio", services.audioState());
        return json(out);
    }

    /** A list-of-strings argument; a single string counts as a list of one. */
    private static List<String> strings(Object v) {
        if (v instanceof List<?> l) return l.stream().map(String::valueOf).toList();
        if (v instanceof String s && !s.isBlank()) return List.of(s);
        return List.of();
    }

    /** The workflows as MCP prompts: each answers its guide topic, with the arguments given. */
    public List<McpStatelessServerFeatures.SyncPromptSpecification> prompts() {
        return List.of(
                prompt("controller", "Drive the visuals for you: you watch and say what works, it adjusts.",
                        arg("mood", "A mood or style to aim for, e.g. \"icy and slow\".", false)),
                prompt("build_look", "Build one look from a description, check it and save it.",
                        arg("brief", "What the look should be, e.g. \"warm, slow spirals, sparse waves\".", true)),
                prompt("curate_configs", "Review saved configs, write their notes and suggest duplicates to remove."),
                prompt("vj", "Perform a track: react to its drops, breakdowns and build-ups as it plays.",
                        arg("track", "The track or style being played.", false)));
    }

    private McpStatelessServerFeatures.SyncPromptSpecification prompt(String name, String description,
                                                                     McpSchema.PromptArgument... arguments) {
        McpSchema.Prompt prompt = McpSchema.Prompt.builder(name).description(description)
                .arguments(List.of(arguments)).build();
        return new McpStatelessServerFeatures.SyncPromptSpecification(prompt, (ctx, request) -> {
            StringBuilder text = new StringBuilder("You are controlling Cthugha Reborn, a music visualiser, through "
                    + "its MCP tools. If you haven't yet, read guide(topic: \"overview\") first. Then follow this "
                    + "workflow.\n\n").append(Guide.topic(name));
            Map<String, Object> given = request.arguments() == null ? Map.of() : request.arguments();
            for (McpSchema.PromptArgument a : arguments) {
                Object v = given.get(a.name());
                if (v != null && !v.toString().isBlank()) {
                    text.append("\n\n").append(Character.toUpperCase(a.name().charAt(0))).append(a.name().substring(1))
                            .append(": ").append(v);
                }
            }
            return McpSchema.GetPromptResult.builder(List.of(new McpSchema.PromptMessage(
                    McpSchema.Role.USER, McpSchema.TextContent.builder(text.toString()).build())))
                    .description(description).build();
        });
    }

    private static McpSchema.PromptArgument arg(String name, String description, boolean required) {
        return McpSchema.PromptArgument.builder(name).description(description).required(required).build();
    }

    private CallToolResult events(Object ctx, Map<String, Object> args) {
        if (eventLog == null) return error(503, "unavailable");
        Number since = (Number) args.get("since");
        Number limitArg = (Number) args.get("limit");
        int limit = limitArg == null ? DEFAULT_EVENTS_LIMIT : Math.min(EventLog.CAPACITY, limitArg.intValue());
        EventLog.Page page = eventLog.read(since == null ? null : since.longValue(), limit);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("next", page.next());
        out.put("missed", page.missed());
        out.put("events", page.events().stream().map(EventLog.Entry::toMap).toList());
        return json(out);
    }

    /** A selector with previews, resolved from a tool's {@code path} and optional {@code option}. */
    private record Selection(EnumParameter<?> selector, int option, Previews.Target target) {
        String name(int i) { return String.valueOf(selector.getOptions().get(i)); }
    }

    /** The selector at {@code path}, or the error to answer: not found or allowed, not previewable, option out of range. */
    private Object select(Map<String, Object> args, boolean optionArg) {
        if (previews == null) return error(503, "unavailable");
        ParamOperations.Result r = ops.node(str(args, "path"));
        if (!r.isOk()) return error(r.status(), r.error());
        if (!(r.node() instanceof EnumParameter<?> e) || e.getOptions().isEmpty()
                || Previews.parse(e.getPreviewUrl(0)).isEmpty()) {
            return error(400, "not_previewable");
        }
        Double opt = optionArg ? num(args, "option") : null;
        int option = opt == null ? e.getValue().intValue() : opt.intValue();
        if (option < 0 || option >= e.getOptions().size()) return error(400, "option_out_of_range");
        Optional<Previews.Target> target = Previews.parse(e.getPreviewUrl(option));
        if (target.isEmpty()) return error(400, "not_previewable");
        return new Selection(e, option, target.get());
    }

    private CallToolResult preview(Object ctx, Map<String, Object> args) {
        Object s = select(args, true);
        if (!(s instanceof Selection sel)) return (CallToolResult) s;
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("path", str(args, "path"));
        meta.put("option", sel.option());
        meta.put("name", sel.name(sel.option()));
        try {
            return switch (sel.target().kind()) {
                case PALETTE -> {
                    PaletteMap map = previews.palette(sel.target().key());
                    meta.put("size", map.size());
                    BufferedImage strip = ContactSheet.strips(
                            List.of(new ContactSheet.Cell(sel.option() + " · " + sel.name(sel.option()), map.getPaletteImage(1))),
                            STRIP_LABEL_W, STRIP_W, 32);
                    yield image(png(strip), "image/png", meta);
                }
                case IMAGE -> image(png(previews.thumbnail(sel.target())), "image/png", meta);
                case VIDEO -> {
                    Previews.Filmstrip strip = previews.filmstrip(previews.video(sel.target().key()));
                    meta.put("frames", strip.frames().stream()
                            .map(f -> Map.of("label", f.label(), "t", Math.round(f.seconds() * 10) / 10.0)).toList());
                    yield image(jpeg(strip.image()), "image/jpeg", meta);
                }
            };
        } catch (NoSuchFileException e) {
            return error(404, "preview_unavailable");
        } catch (IOException e) {
            LOG.warn("Preview of {} option {} failed", str(args, "path"), sel.option(), e);
            return error(500, "preview_failed");
        }
    }

    private CallToolResult contactSheet(Object ctx, Map<String, Object> args) {
        Object s = select(args, false);
        if (!(s instanceof Selection sel)) return (CallToolResult) s;
        EnumParameter<?> e = sel.selector();
        boolean palettes = sel.target().kind() == Previews.Kind.PALETTE;
        String group = str(args, "group");
        Map<String, Integer> groups = new LinkedHashMap<>();
        List<Integer> indices = new ArrayList<>();
        for (int i = 0; i < e.getOptions().size(); i++) {
            String g = e.getGroup(i);
            if (g != null) groups.merge(g, 1, Integer::sum);
            if (group == null || group.equals(g)) indices.add(i);
        }
        if (group != null && !groups.containsKey(group)) return error(400, "no_such_group");
        Double fromArg = num(args, "from");
        Double countArg = num(args, "count");
        int from = fromArg == null ? 0 : Math.max(0, fromArg.intValue());
        int count = countArg == null ? (palettes ? PALETTE_SHEET_COUNT : SHEET_COUNT) : countArg.intValue();
        if (count < 1 || count > MAX_SHEET_COUNT) return error(400, "invalid_count");
        List<Integer> page = indices.subList(Math.min(from, indices.size()), Math.min(from + count, indices.size()));
        List<ContactSheet.Cell> cells = new ArrayList<>();
        List<Map<String, Object>> shown = new ArrayList<>();
        for (int i : page) {
            BufferedImage thumb;
            try {
                Previews.Target t = Previews.parse(e.getPreviewUrl(i)).orElseThrow(() -> new NoSuchFileException(e.getPreviewUrl(i)));
                thumb = palettes ? previews.palette(t.key()).getPaletteImage(1) : previews.thumbnail(t);
            } catch (IOException ex) {
                LOG.warn("No preview of {} option {}", str(args, "path"), i, ex);
                thumb = null;
            }
            cells.add(new ContactSheet.Cell(i + " · " + sel.name(i), thumb));
            shown.add(Map.of("index", i, "name", sel.name(i)));
        }
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("path", str(args, "path"));
        if (group != null) meta.put("group", group);
        meta.put("total", indices.size());
        meta.put("from", from);
        meta.put("shown", shown);
        if (from + page.size() < indices.size()) meta.put("next", from + page.size());
        if (!groups.isEmpty()) meta.put("groups", groups);
        if (cells.isEmpty()) return json(meta);
        try {
            return palettes
                    ? image(png(ContactSheet.strips(cells, STRIP_LABEL_W, STRIP_W, STRIP_H)), "image/png", meta)
                    : image(jpeg(ContactSheet.grid(cells, SHEET_COLUMNS, SHEET_CELL_W, SHEET_CELL_H)), "image/jpeg", meta);
        } catch (IOException ex) {
            return error(500, "encode_failed");
        }
    }

    private CallToolResult paletteColours(Object ctx, Map<String, Object> args) {
        Object s = select(args, true);
        if (!(s instanceof Selection sel)) return (CallToolResult) s;
        if (sel.target().kind() != Previews.Kind.PALETTE) return error(400, "not_a_palette");
        PaletteMap map;
        try {
            map = previews.palette(sel.target().key());
        } catch (NoSuchFileException e) {
            return error(404, "preview_unavailable");
        } catch (IOException e) {
            return error(500, "preview_failed");
        }
        Double samplesArg = num(args, "samples");
        int samples = samplesArg == null ? DEFAULT_SAMPLES : samplesArg.intValue();
        if (samples < 2) return error(400, "invalid_samples");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("path", str(args, "path"));
        out.put("option", sel.option());
        out.put("name", sel.name(sel.option()));
        out.put("size", map.size());
        out.put("colours", sampleColours(map.colors, samples));
        return json(out);
    }

    /** {@code samples} entries of {@code colors} (all of them if there are fewer) at evenly spaced indices, first and last included, as index → {@code #rrggbb}. */
    static Map<String, String> sampleColours(int[] colors, int samples) {
        Map<String, String> out = new LinkedHashMap<>();
        int n = Math.min(samples, colors.length);
        for (int k = 0; k < n; k++) {
            int i = n == 1 ? 0 : (int) Math.round((double) k * (colors.length - 1) / (n - 1));
            out.put(Integer.toString(i), String.format(Locale.ROOT, "#%06x", colors[i] & 0xFFFFFF));
        }
        return out;
    }

    private CallToolResult image(byte[] bytes, String mime, Map<String, Object> meta) {
        return CallToolResult.builder()
                .addContent(McpSchema.ImageContent.builder(Base64.getEncoder().encodeToString(bytes), mime).build())
                .addTextContent(write(meta))
                .build();
    }

    /** The calling client's name, put in the transport context by {@link McpEndpoint}. */
    private static String client(Object ctx) {
        Object client = ctx instanceof McpTransportContext tc ? tc.get(McpEndpoint.CLIENT_KEY) : null;
        return client == null ? "unknown" : client.toString();
    }

    // ---------------------------------------------------------------------------------------------
    // Results
    // ---------------------------------------------------------------------------------------------

    private CallToolResult result(ParamOperations.Result r) {
        if (!r.isOk()) return error(r.status(), r.error());
        ObjectNode node = serializer.serialize(r.node());
        r.extras().forEach(node::putPOJO);
        return text(node.toString());
    }

    private CallToolResult error(int status, String code) {
        return CallToolResult.builder()
                .addTextContent(write(Map.of("error", code, "status", status)))
                .isError(true)
                .build();
    }

    private CallToolResult json(Object value) {
        return text(write(value));
    }

    private static CallToolResult text(String text) {
        return CallToolResult.builder().addTextContent(text).build();
    }

    private String write(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] png(BufferedImage image) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    private static byte[] jpeg(BufferedImage image) throws IOException {
        BufferedImage rgb = image;
        if (image.getType() != BufferedImage.TYPE_INT_RGB) {
            rgb = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_RGB);
            rgb.getGraphics().drawImage(image, 0, 0, null);
        }
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ImageOutputStream ios = ImageIO.createImageOutputStream(out)) {
            writer.setOutput(ios);
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(JPEG_QUALITY);
            writer.write(null, new IIOImage(rgb, null, null), param);
        } finally {
            writer.dispose();
        }
        return out.toByteArray();
    }

    // ---------------------------------------------------------------------------------------------
    // Schema and argument helpers
    // ---------------------------------------------------------------------------------------------

    private static SyncToolSpecification tool(String name, String description, Map<String, Object> schema,
                                              BiFunction<Object, Map<String, Object>, CallToolResult> handler) {
        McpSchema.Tool tool = McpSchema.Tool.builder(name, schema).description(description).build();
        return new SyncToolSpecification(tool, (ctx, request) ->
                handler.apply(ctx, request.arguments() == null ? Map.of() : request.arguments()));
    }

    private record Prop(String name, Map<String, Object> schema) {}

    private record Required(List<String> names) {}

    private static Required required(String... names) {
        return new Required(List.of(names));
    }

    /** A property; a null type accepts a number, boolean or string. */
    private static Prop prop(String name, String type, String description) {
        Map<String, Object> s = new LinkedHashMap<>();
        if (type != null) {
            s.put("type", type);
            if (type.equals("array")) s.put("items", Map.of("type", "string"));
        } else {
            s.put("type", List.of("number", "boolean", "string"));
        }
        s.put("description", description);
        return new Prop(name, s);
    }

    private static Map<String, Object> schema(Object... parts) {
        Map<String, Object> properties = new LinkedHashMap<>();
        List<String> required = List.of();
        for (Object part : parts) {
            if (part instanceof Prop p) properties.put(p.name(), p.schema());
            if (part instanceof Required r) required = r.names();
        }
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("type", "object");
        s.put("properties", properties);
        if (!required.isEmpty()) s.put("required", required);
        return s;
    }

    private static String str(Map<String, Object> args, String name) {
        Object v = args.get(name);
        return v == null ? null : v.toString();
    }

    private static Double num(Map<String, Object> args, String name) {
        Object v = args.get(name);
        if (v instanceof Number n) return n.doubleValue();
        if (v instanceof String s && !s.isBlank()) {
            try {
                return Double.parseDouble(s.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private static Boolean bool(Map<String, Object> args, String name) {
        Object v = args.get(name);
        if (v instanceof Boolean b) return b;
        if (v instanceof String s) return Boolean.parseBoolean(s);
        return null;
    }

    /** A value argument as the text {@code ParamValues} parses: booleans become 1/0, whole numbers lose their ".0". */
    static String valueText(Object v) {
        if (v == null) return null;
        if (v instanceof Boolean b) return b ? "1" : "0";
        if (v instanceof Double d && d == Math.rint(d) && !Double.isInfinite(d)) return Long.toString(d.longValue());
        return v.toString();
    }
}
