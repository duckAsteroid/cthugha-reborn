package io.github.duckasteroid.cthugha.binding;

import com.asteroid.duck.opengl.util.audio.music.MusicEvent;
import com.asteroid.duck.opengl.util.audio.music.MusicState;
import com.asteroid.duck.opengl.util.audio.music.Section;
import io.github.duckasteroid.cthugha.display.MusicClock;

/**
 * The {@code music.} object in binding scripts: render-core's music analysis (intensity, key,
 * sections and structural events), read through the shared {@link MusicClock}. Before audio is
 * up every value is {@link MusicState#INITIAL}'s, {@link #keyTonic()} is −1, no flag is set and
 * every {@code since…()} is {@link MusicClock#NEVER}.
 *
 * <p>Events come in two shapes, one per kind of binding. A trigger needs a condition that goes
 * false→true once per event, so each event has a flag ({@link #drop()}, …) that is true for
 * exactly one tick, landing on the next beat when the tempo is locked. An animation needs to know
 * how long ago the event happened, to shape its own reaction over time, so each event also has a
 * {@code since…()} in seconds from when it was detected: e.g. a zoom punch that decays after each
 * drop, {@code Math.exp(-2 * music.sinceDrop())}, or a 4-second glow after a track change,
 * {@code music.sinceTrackChange() < 4 ? 1 : 0}.</p>
 */
public final class MusicHelpers {

    static final MusicHelpers INSTANCE = new MusicHelpers();

    private static volatile MusicClock clock;

    private MusicHelpers() {}

    static void setClock(MusicClock c) {
        clock = c;
    }

    private static MusicState s() {
        MusicClock c = clock;
        return c != null ? c.state() : MusicState.INITIAL;
    }

    private static boolean fired(MusicEvent.Type type) {
        MusicClock c = clock;
        return c != null && c.fired(type);
    }

    private static double since(MusicEvent.Type type) {
        MusicClock c = clock;
        return c != null ? c.secondsSince(type) : MusicClock.NEVER;
    }

    // ---- Levels, [0, 1] unless stated ----

    /** Loudness relative to the music's own recent range: near 1 in the main body, low in breakdowns. */
    public double intensity() { return s().intensity(); }
    /** Level below 150 Hz relative to its recent range (a level, not a hit: see {@code kick()}). */
    public double bassLevel() { return s().bass(); }
    /** Spectral centroid: 200 Hz → 0, 8 kHz → 1. */
    public double brightness() { return s().brightness(); }
    /** Spectral flatness: tones ≈ 0, noise ≈ 1; rises with risers and sweeps. */
    public double noisiness() { return s().noisiness(); }
    /** Onsets per second over the last 3 s; 8/s = 1. */
    public double busyness() { return s().busyness(); }
    /** Kicks per second over the last 3 s; 2.5/s = 1. */
    public double kickRate() { return s().kickRate(); }
    /** Share of energy below 250 Hz; low + mid + high = 1. */
    public double low() { return s().low(); }
    /** Share of energy from 250 Hz to 4 kHz. */
    public double mid() { return s().mid(); }
    /** Share of energy above 4 kHz. */
    public double high() { return s().high(); }
    /** Energy (intensity, busyness, brightness, kick rate, tempo); 0.5 neutral. */
    public double arousal() { return s().arousal(); }
    /** A weak positive/negative hint (major vs minor, brightness); 0.5 neutral. */
    public double valence() { return s().valence(); }
    /** 400 ms RMS level in dBFS, about −120 to 0. */
    public double levelDb() { return s().levelDb(); }

    // ---- Key ----

    /** Tonic of the key, 0 = C … 11 = B; −1 while unknown. */
    public int keyTonic() {
        var key = s().key();
        return key != null ? key.tonic() : -1;
    }

    /** True for a major key; false for minor or while unknown. */
    public boolean keyMajor() {
        var key = s().key();
        return key != null && key.major();
    }

    /** Confidence in the key, [0, 1]; 0 while unknown. */
    public double keyConfidence() {
        return s().key() != null ? s().keyConfidence() : 0.0;
    }

    // ---- Sections ----

    /** Below −60 dBFS for the last 1.5 s. */
    public boolean silent() { return s().silent(); }
    /** In the main body of the music (also music without a kick). */
    public boolean groove() { return s().section() == Section.GROOVE; }
    /** The kick has dropped out and the energy fallen. */
    public boolean breakdown() { return s().section() == Section.BREAKDOWN; }
    /** Tension building in a breakdown. */
    public boolean buildup() { return s().section() == Section.BUILDUP; }

    /** Seconds since the current section began. */
    public double sectionTime() {
        MusicState st = s();
        return Math.max(0.0, st.time() - st.sectionStart());
    }

    /** How different the last 4 s sound from the 16 s before; ≥ 0, a section change fires around 1.2–1.5. */
    public double novelty() { return s().novelty(); }

    // ---- Event flags: true for one tick ----

    public boolean drop() { return fired(MusicEvent.Type.DROP); }
    public boolean breakdownStart() { return fired(MusicEvent.Type.BREAKDOWN_START); }
    public boolean buildupStart() { return fired(MusicEvent.Type.BUILDUP_START); }
    public boolean sectionChange() { return fired(MusicEvent.Type.SECTION_CHANGE); }
    public boolean trackChange() { return fired(MusicEvent.Type.TRACK_CHANGE); }
    public boolean musicStart() { return fired(MusicEvent.Type.MUSIC_START); }
    public boolean silenceStart() { return fired(MusicEvent.Type.SILENCE_START); }

    // ---- Seconds since each event was detected ----

    public double sinceDrop() { return since(MusicEvent.Type.DROP); }
    public double sinceBreakdownStart() { return since(MusicEvent.Type.BREAKDOWN_START); }
    public double sinceBuildupStart() { return since(MusicEvent.Type.BUILDUP_START); }
    public double sinceSectionChange() { return since(MusicEvent.Type.SECTION_CHANGE); }
    public double sinceTrackChange() { return since(MusicEvent.Type.TRACK_CHANGE); }
    public double sinceMusicStart() { return since(MusicEvent.Type.MUSIC_START); }
    public double sinceSilenceStart() { return since(MusicEvent.Type.SILENCE_START); }
}
