package io.github.duckasteroid.cthugha.mcp;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.duckasteroid.cthugha.img.RandomImageSource;
import io.github.duckasteroid.cthugha.map.MapFileReader;
import io.github.duckasteroid.cthugha.map.PaletteMap;
import io.github.duckasteroid.cthugha.video.VideoEntry;
import io.github.duckasteroid.cthugha.video.VideoLibrary;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * The pictures behind a selector option's preview URL (the {@code /api/v1/…/preview/…} path an
 * {@code EnumParameter} carries for each option), read from the libraries the REST preview
 * endpoints use, so agents see what the remote UI shows: palette strips, image thumbnails and
 * video thumbnails, plus a video's filmstrip.
 */
public final class Previews {

    private static final Logger LOG = LoggerFactory.getLogger(Previews.class);
    private static final ObjectMapper JSON = new ObjectMapper();

    /** The long-edge cap of a thumbnail, as the REST preview endpoints use. */
    public static final int THUMBNAIL_MAX_DIM = 240;
    /** Most chapters a filmstrip shows. */
    static final int MAX_CHAPTER_FRAMES = 6;
    /** Frames a filmstrip shows of a video without chapters. */
    static final int PLAIN_FRAMES = 4;
    private static final int FILMSTRIP_COLUMNS = 3;

    static final String MAPS = "/api/v1/maps/preview/";
    static final String IMAGES = "/api/v1/images/preview/";
    static final String VIDEOS = "/api/v1/videos/preview/";

    /** What a preview URL shows. */
    enum Kind { PALETTE, IMAGE, VIDEO }

    /** A parsed preview URL: its kind and the library key (palette name, image name, video file). */
    record Target(Kind kind, String key) {}

    /** One frame of a filmstrip: its label and time in seconds. */
    record StripFrame(String label, double seconds) {}

    /** A filmstrip: the frames shown and the picture of them. */
    record Filmstrip(List<StripFrame> frames, BufferedImage image) {}

    private final Path mapsDir;
    private final MapFileReader maps;
    private final RandomImageSource images;
    private final VideoLibrary videos;

    public Previews(Path mapsDir, MapFileReader maps, RandomImageSource images, VideoLibrary videos) {
        this.mapsDir = mapsDir;
        this.maps = maps;
        this.images = images;
        this.videos = videos;
    }

    /** The kind and key of {@code url}, or empty if it isn't a preview URL this class serves. */
    static Optional<Target> parse(String url) {
        if (url == null) return Optional.empty();
        if (url.startsWith(MAPS)) return Optional.of(new Target(Kind.PALETTE, url.substring(MAPS.length())));
        if (url.startsWith(IMAGES)) return Optional.of(new Target(Kind.IMAGE, url.substring(IMAGES.length())));
        if (url.startsWith(VIDEOS)) return Optional.of(new Target(Kind.VIDEO, url.substring(VIDEOS.length())));
        return Optional.empty();
    }

    /** The palette named {@code name} ({@code maps/<name>.MAP}), read without making it active. */
    PaletteMap palette(String name) throws IOException {
        Path file = mapsDir.resolve(name + ".MAP");
        if (!Files.exists(file)) throw new NoSuchFileException(file.toString());
        return maps.load(file);
    }

    /** The thumbnail of {@code target}: a palette's strip (one pixel per entry, 32 high), or an image's or video's thumbnail. */
    BufferedImage thumbnail(Target target) throws IOException {
        return switch (target.kind()) {
            case PALETTE -> palette(target.key()).getPaletteImage(MapFileReader.PREVIEW_HEIGHT);
            case IMAGE -> {
                Path file = images.findByDisplayName(target.key())
                        .orElseThrow(() -> new NoSuchFileException(target.key()));
                yield ImageIO.read(new ByteArrayInputStream(images.loadThumbnail(file, THUMBNAIL_MAX_DIM)));
            }
            case VIDEO -> ImageIO.read(videos.thumbnailFile(video(target.key()), THUMBNAIL_MAX_DIM).toFile());
        };
    }

    VideoEntry video(String file) throws IOException {
        return videos.findByFile(file).orElseThrow(() -> new NoSuchFileException(file));
    }

    /**
     * The frames a video's filmstrip shows: one per chapter, 10% of the way into it, up to
     * {@link #MAX_CHAPTER_FRAMES}; for a video without chapters, {@link #PLAIN_FRAMES} evenly spaced
     * through its {@code length} (seconds), labelled with their time.
     */
    static List<StripFrame> stripFrames(VideoEntry entry, double length) {
        List<StripFrame> out = new ArrayList<>();
        if (!entry.chapters().isEmpty()) {
            for (VideoEntry.Chapter c : entry.chapters()) {
                if (out.size() == MAX_CHAPTER_FRAMES) break;
                out.add(new StripFrame(c.name(), c.start() + 0.1 * (c.end() - c.start())));
            }
            return out;
        }
        for (int k = 1; k <= PLAIN_FRAMES; k++) {
            double t = length * k / (PLAIN_FRAMES + 1);
            out.add(new StripFrame(clock(t), t));
        }
        return out;
    }

    /** {@code seconds} as m:ss. */
    static String clock(double seconds) {
        long s = Math.round(seconds);
        return String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60);
    }

    /**
     * The filmstrip of {@code entry}, made once and cached beside the video's thumbnail as
     * {@code <file>.strip-<key>.png} with its frames in {@code <file>.strip-<key>.json}, the key
     * following its chapters so editing them makes a new one (older strips of the video are deleted).
     */
    Filmstrip filmstrip(VideoEntry entry) throws IOException {
        String key = Integer.toHexString(entry.chapters().hashCode());
        Path video = videos.pathOf(entry);
        Path png = video.resolveSibling(entry.file() + ".strip-" + key + ".png");
        Path json = video.resolveSibling(entry.file() + ".strip-" + key + ".json");
        if (Files.exists(png) && Files.exists(json)) {
            try {
                List<StripFrame> frames = List.of(JSON.readValue(json.toFile(), StripFrame[].class));
                BufferedImage image = ImageIO.read(png.toFile());
                if (image != null) return new Filmstrip(frames, image);
            } catch (IOException e) {
                LOG.warn("Unreadable cached filmstrip of {}; making it again", video, e);
            }
        }
        List<StripFrame> frames = new ArrayList<>();
        VideoLibrary.Frames decoded = videos.frames(entry, length -> {
            frames.addAll(stripFrames(entry, entry.durationSeconds() != null ? entry.durationSeconds() : length));
            return frames.stream().map(StripFrame::seconds).toList();
        }, THUMBNAIL_MAX_DIM);
        List<ContactSheet.Cell> cells = new ArrayList<>();
        for (int i = 0; i < frames.size(); i++) {
            cells.add(new ContactSheet.Cell(frames.get(i).label(), decoded.images().get(i)));
        }
        BufferedImage image = ContactSheet.grid(cells, FILMSTRIP_COLUMNS, THUMBNAIL_MAX_DIM, THUMBNAIL_MAX_DIM * 9 / 16);
        deleteOldStrips(video, entry.file());
        ImageIO.write(image, "png", png.toFile());
        JSON.writeValue(json.toFile(), frames);
        return new Filmstrip(frames, image);
    }

    private static void deleteOldStrips(Path video, String file) {
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(video.getParent(), file + ".strip-*")) {
            for (Path p : ds) Files.deleteIfExists(p);
        } catch (IOException e) {
            LOG.warn("Cannot clear old filmstrips of {}", video, e);
        }
    }
}
