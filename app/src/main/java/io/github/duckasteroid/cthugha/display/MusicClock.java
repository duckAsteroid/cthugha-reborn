package io.github.duckasteroid.cthugha.display;

import com.asteroid.duck.opengl.util.audio.music.MusicEvent;
import com.asteroid.duck.opengl.util.audio.music.MusicState;
import com.asteroid.duck.opengl.util.audio.music.MusicStateSink;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.function.LongSupplier;

/**
 * The app's view of render-core's music analysis ({@link MusicStateSink}): the latest
 * {@link MusicState}, and its {@link MusicEvent}s turned into something every binding can read.
 *
 * <p>render-core hands each event out once, from a queue. {@link #tick()} drains it once per
 * frame, before the bindings tick, and for each event type keeps:</p>
 * <ul>
 *   <li>a <b>flag</b> ({@link #fired}) that is true for exactly one tick, so every trigger
 *   watching it sees one false→true edge per event. The flag waits for the next beat
 *   ({@link BeatClock#beatCount()} going up) so changes land on the beat; with no tempo lock
 *   (no BPM, or confidence below {@value #SNAP_MIN_CONFIDENCE}) it rises at once, and it never
 *   waits longer than {@value #SNAP_MAX_WAIT_SECONDS} s;</li>
 *   <li>the <b>time it was detected</b>, so {@link #secondsSince} lets animations shape their own
 *   reaction to it.</li>
 * </ul>
 *
 * <p>{@link #tick()} and the event getters run on the GL thread; {@link #state()} is safe on any.</p>
 */
public final class MusicClock {

    /** Beat-tracker confidence needed before event flags wait for the beat. */
    static final double SNAP_MIN_CONFIDENCE = 0.3;
    /** Longest an event flag waits for a beat before rising anyway. */
    static final double SNAP_MAX_WAIT_SECONDS = 2.0;
    /** What {@link #secondsSince} returns before an event type has happened. */
    public static final double NEVER = 1e9;

    /** What the analyser provides. */
    public interface Source {
        /** The latest state; never null. */
        MusicState state();
        /** The oldest undelivered event, or null. */
        MusicEvent pollEvent();
    }

    private final Source source;
    private final BeatClock beats;
    private final LongSupplier nanoTime;

    /** Detection time, in {@link #nanoTime} seconds, of the latest event of each type. */
    private final Map<MusicEvent.Type, Double> detectedAt = new EnumMap<>(MusicEvent.Type.class);
    /** Drained events whose flag hasn't risen yet, waiting for the beat. */
    private final Set<MusicEvent.Type> pending = EnumSet.noneOf(MusicEvent.Type.class);
    private double pendingSince;
    /** Flags raised this tick. */
    private final Set<MusicEvent.Type> fired = EnumSet.noneOf(MusicEvent.Type.class);
    private MusicEvent.Type lastEvent;
    private long lastBeatCount = Long.MIN_VALUE;

    /**
     * @param beats    the beat clock events snap to; may be null (no snapping)
     * @param nanoTime the time source, {@link System#nanoTime()} scale
     */
    public MusicClock(Source source, BeatClock beats, LongSupplier nanoTime) {
        this.source = source;
        this.beats = beats;
        this.nanoTime = nanoTime;
    }

    public MusicClock(Source source, BeatClock beats) {
        this(source, beats, System::nanoTime);
    }

    /** Adapts a live {@link MusicStateSink}. */
    public static Source of(MusicStateSink sink) {
        return new Source() {
            @Override public MusicState state() { return sink.state(); }
            @Override public MusicEvent pollEvent() { return sink.pollEvent(); }
        };
    }

    /** Drains new events and decides which flags rise this tick. Call once per frame, before bindings tick. */
    public void tick() {
        double now = now();
        fired.clear();
        for (MusicEvent e; (e = source.pollEvent()) != null; ) {
            if (pending.isEmpty()) pendingSince = now;
            pending.add(e.type());
            detectedAt.put(e.type(), now);
            lastEvent = e.type();
        }
        boolean onBeat = beatStarted();
        if (!pending.isEmpty() && (onBeat || !locked() || now - pendingSince >= SNAP_MAX_WAIT_SECONDS)) {
            fired.addAll(pending);
            pending.clear();
        }
    }

    /** True if the beat count went up since the last tick (always false the first time). */
    private boolean beatStarted() {
        if (beats == null) return false;
        long count = beats.beatCount();
        boolean started = lastBeatCount != Long.MIN_VALUE && count != lastBeatCount;
        lastBeatCount = count;
        return started;
    }

    private boolean locked() {
        if (beats == null) return false;
        double bpm = beats.bpm();
        return !Double.isNaN(bpm) && bpm > 0 && beats.confidence() >= SNAP_MIN_CONFIDENCE;
    }

    private double now() {
        return nanoTime.getAsLong() / 1e9;
    }

    /** The latest analysis; {@link MusicState#INITIAL} before any audio. */
    public MusicState state() {
        return source.state();
    }

    /** True on the one tick this event type's flag rises. */
    public boolean fired(MusicEvent.Type type) {
        return fired.contains(type);
    }

    /** Seconds since this event type was last detected; {@link #NEVER} if it hasn't been. */
    public double secondsSince(MusicEvent.Type type) {
        Double at = detectedAt.get(type);
        return at == null ? NEVER : now() - at;
    }

    /** The most recently detected event type, or null before any. */
    public MusicEvent.Type lastEvent() {
        return lastEvent;
    }
}
