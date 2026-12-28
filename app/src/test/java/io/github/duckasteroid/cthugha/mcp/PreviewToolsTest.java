package io.github.duckasteroid.cthugha.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.duckasteroid.cthugha.binding.BindingSystem;
import io.github.duckasteroid.cthugha.img.RandomImageSource;
import io.github.duckasteroid.cthugha.map.MapFileReader;
import io.github.duckasteroid.cthugha.params.ContainerNode;
import io.github.duckasteroid.cthugha.params.action.ActionContext;
import io.github.duckasteroid.cthugha.params.values.DoubleParameter;
import io.github.duckasteroid.cthugha.params.values.EnumParameter;
import io.github.duckasteroid.cthugha.remote.ParamOperations;
import io.github.duckasteroid.cthugha.remote.ParamSerializer;
import io.github.duckasteroid.cthugha.video.VideoEntry;
import io.github.duckasteroid.cthugha.video.VideoLibrary;
import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.server.McpStatelessServerFeatures.SyncToolSpecification;
import io.modelcontextprotocol.spec.McpSchema;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@code preview}, {@code contact_sheet} and {@code palette_colours} over palette and image libraries in a temp dir. */
class PreviewToolsTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private EnumParameter<String> map;
    private Map<String, SyncToolSpecification> tools;

    @TempDir
    Path dir;

    @BeforeEach
    void setUp() throws IOException {
        Path maps = Files.createDirectories(dir.resolve("maps"));
        writeMap(maps.resolve("RAMP.MAP"), i -> new int[] {i, i, i});
        writeMap(maps.resolve("RED.MAP"), i -> new int[] {255, 0, 0});
        Path images = Files.createDirectories(dir.resolve("images"));
        writePng(Files.createDirectories(images.resolve("space")).resolve("nebula.png"), 0x3050ff);
        writePng(images.resolve("space").resolve("star.png"), 0xffffff);
        writePng(Files.createDirectories(images.resolve("faces")).resolve("eye.png"), 0x00ff00);

        ContainerNode root = new ContainerNode("Root");
        List<String> paletteNames = List.of("RAMP", "RED");
        map = new EnumParameter<>("Map", paletteNames);
        map.withPreviewUrls(i -> "/api/v1/maps/preview/" + paletteNames.get(i));
        root.addChild(map);
        List<String> imageNames = List.of("NEBULA", "STAR", "EYE");
        List<String> groups = List.of("space", "space", "faces");
        EnumParameter<String> image = new EnumParameter<>("Image", imageNames);
        image.withPreviewUrls(i -> "/api/v1/images/preview/" + imageNames.get(i));
        image.withGroups(groups::get);
        root.addChild(image);
        root.addChild(new DoubleParameter("Amplitude", 0, 10, 2.0));

        ActionContext ctx = new ActionContext() {
            @Override public void notify(String message) { }
            @Override public Random rng() { return new Random(1); }
        };
        BindingSystem bindings = new BindingSystem();
        root.addChild(bindings);
        ParamOperations ops = new ParamOperations(root, bindings, ctx, () -> { }, null, "mcp");
        Previews previews = new Previews(maps, new MapFileReader(maps), new RandomImageSource(images),
                new VideoLibrary(dir.resolve("videos")));
        McpTools mcp = new McpTools(root, bindings, ops, new ParamSerializer(bindings), () -> null, null, null, previews);
        tools = new java.util.HashMap<>();
        mcp.specifications().forEach(s -> tools.put(s.tool().name(), s));
    }

    private static void writeMap(Path file, java.util.function.IntFunction<int[]> rgb) throws IOException {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 256; i++) {
            int[] c = rgb.apply(i);
            sb.append(c[0]).append(' ').append(c[1]).append(' ').append(c[2]).append('\n');
        }
        Files.writeString(file, sb);
    }

    private static void writePng(Path file, int rgb) throws IOException {
        BufferedImage img = new BufferedImage(400, 300, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < 300; y++) for (int x = 0; x < 400; x++) img.setRGB(x, y, rgb);
        ImageIO.write(img, "png", file.toFile());
    }

    private CallToolResult call(String tool, Map<String, Object> args) {
        return tools.get(tool).callHandler().apply(McpTransportContext.EMPTY, new McpSchema.CallToolRequest(tool, args));
    }

    private JsonNode text(CallToolResult r) throws IOException {
        McpSchema.TextContent t = (McpSchema.TextContent) r.content().stream()
                .filter(c -> c instanceof McpSchema.TextContent).findFirst().orElseThrow();
        return mapper.readTree(t.text());
    }

    private static BufferedImage image(CallToolResult r) throws IOException {
        McpSchema.ImageContent img = (McpSchema.ImageContent) r.content().getFirst();
        return ImageIO.read(new ByteArrayInputStream(Base64.getDecoder().decode(img.data())));
    }

    @Test
    void previewShowsOneOptionWithoutSelectingIt() throws IOException {
        CallToolResult r = call("preview", Map.of("path", "Image", "option", 2));
        assertFalse(Boolean.TRUE.equals(r.isError()), r.toString());
        BufferedImage img = image(r);
        assertEquals(Previews.THUMBNAIL_MAX_DIM, img.getWidth(), "the REST thumbnail size");
        assertEquals(0x00ff00, img.getRGB(10, 10) & 0xFFFFFF);
        assertEquals("EYE", text(r).get("name").asText());

        JsonNode palette = text(call("preview", Map.of("path", "Map", "option", 1)));
        assertEquals(256, palette.get("size").asInt());
        assertEquals(0, map.getValue().intValue(), "previewing doesn't select");

        assertEquals("RAMP", text(call("preview", Map.of("path", "Map"))).get("name").asText(),
                "no option previews the current one");
    }

    @Test
    void errorsMatchTheRestCodes() throws IOException {
        assertEquals("not_previewable", text(call("preview", Map.of("path", "Amplitude"))).get("error").asText());
        assertEquals("option_out_of_range", text(call("preview", Map.of("path", "Map", "option", 9))).get("error").asText());
        assertEquals("not_found", text(call("preview", Map.of("path", "Nope"))).get("error").asText());
        assertEquals("not_a_palette", text(call("palette_colours", Map.of("path", "Image"))).get("error").asText());
        assertEquals("no_such_group", text(call("contact_sheet", Map.of("path", "Image", "group", "cats"))).get("error").asText());
    }

    @Test
    void contactSheetPagesAndFiltersByGroup() throws IOException {
        CallToolResult all = call("contact_sheet", Map.of("path", "Image", "count", 2));
        JsonNode meta = text(all);
        assertEquals(3, meta.get("total").asInt());
        assertEquals(2, meta.get("shown").size());
        assertEquals(2, meta.get("next").asInt());
        assertEquals(2, meta.get("groups").get("space").asInt());
        assertTrue(image(all).getWidth() > 2 * 160, "two cells side by side");

        JsonNode faces = text(call("contact_sheet", Map.of("path", "Image", "group", "faces")));
        assertEquals(1, faces.get("total").asInt());
        assertEquals(2, faces.get("shown").get(0).get("index").asInt(), "indices are the selector's, for set_value");
        assertFalse(faces.has("next"));

        BufferedImage palettes = image(call("contact_sheet", Map.of("path", "Map")));
        assertTrue(palettes.getHeight() < palettes.getWidth(), "two stacked strips");
    }

    @Test
    void paletteColoursSamplesEvenlyIncludingBothEnds() throws IOException {
        JsonNode r = text(call("palette_colours", Map.of("path", "Map", "option", 0, "samples", 4)));
        JsonNode colours = r.get("colours");
        assertEquals(List.of("0", "85", "170", "255"), iterator(colours));
        assertEquals("#000000", colours.get("0").asText());
        assertEquals("#555555", colours.get("85").asText());
        assertEquals("#ffffff", colours.get("255").asText());
        assertEquals(256, text(call("palette_colours", Map.of("path", "Map", "samples", 256))).get("colours").size());
        assertEquals(0, map.getValue().intValue(), "reading colours doesn't select");
    }

    private static List<String> iterator(JsonNode obj) {
        List<String> out = new java.util.ArrayList<>();
        obj.fieldNames().forEachRemaining(out::add);
        return out;
    }

    @Test
    void filmstripFramesFollowChaptersOrSpreadThroughTheVideo() {
        VideoEntry chaptered = new VideoEntry("a.mp4", "A", null, null, List.of(), 100.0,
                List.of(new VideoEntry.Chapter("Intro", 0, 10), new VideoEntry.Chapter("Drop", 10, 60)), null);
        assertEquals(List.of(new Previews.StripFrame("Intro", 1.0), new Previews.StripFrame("Drop", 15.0)),
                Previews.stripFrames(chaptered, 100));

        List<VideoEntry.Chapter> many = new java.util.ArrayList<>();
        for (int i = 0; i < 9; i++) many.add(new VideoEntry.Chapter("C" + i, i * 10, i * 10 + 10));
        assertEquals(Previews.MAX_CHAPTER_FRAMES,
                Previews.stripFrames(new VideoEntry("b.mp4", "B", null, null, List.of(), 90.0, many, null), 90).size());

        List<Previews.StripFrame> plain = Previews.stripFrames(
                new VideoEntry("c.mp4", "C", null, null, List.of(), null, List.of(), null), 100);
        assertEquals(List.of(20.0, 40.0, 60.0, 80.0), plain.stream().map(Previews.StripFrame::seconds).toList());
        assertEquals("0:20", plain.getFirst().label());
    }

    @Test
    void labelsAreCutToFit() {
        assertEquals("abc", ContactSheet.fit("abc", 10, String::length));
        assertEquals("abcdefgh…", ContactSheet.fit("abcdefghijkl", 9, String::length));
    }
}
