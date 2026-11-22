package io.github.duckasteroid.cthugha.display;

import com.asteroid.duck.opengl.util.audio.music.MusicEvent;
import com.asteroid.duck.opengl.util.audio.music.MusicState;
import com.asteroid.duck.opengl.util.audio.music.Section;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MusicClockTest {

    private static final long MS = 1_000_000L;

    /** An analyser whose events the test queues by hand. */
    static final class FakeMusic implements MusicClock.Source {
        final Deque<MusicEvent> events = new ArrayDeque<>();
        MusicState state = MusicState.INITIAL;

        void emit(MusicEvent.Type type) {
            events.add(new MusicEvent(type, 0, Section.GROOVE));
        }

        @Override public MusicState state() { return state; }
        @Override public MusicEvent pollEvent() { return events.poll(); }
    }

    /** A beat tracker the test moves by hand. */
    static final class FakeBeats implements BeatClock.Source {
        double bpm = 128;
        float confidence = 0.9f;
        long beatCount = 10;

        @Override public double bpm() { return bpm; }
        @Override public float confidence() { return confidence; }
        @Override public double beatPhase() { return 0.5; }
        @Override public long beatCount() { return beatCount; }
        @Override public float kickStrength() { return 0; }
    }

    private final AtomicLong nanos = new AtomicLong();
    private FakeMusic music;
    private FakeBeats beats;
    private MusicClock clock;

    @BeforeEach
    void setUp() {
        music = new FakeMusic();
        beats = new FakeBeats();
        clock = new MusicClock(music, new BeatClock(beats, () -> BeatClock.TempoScale.NORMAL), nanos::get);
        clock.tick(); // establishes the beat count
    }

    private void advance(long millis) {
        nanos.addAndGet(millis * MS);
    }

    @Test
    void aLockedEventFlagWaitsForTheNextBeatThenLastsOneTick() {
        music.emit(MusicEvent.Type.DROP);
        advance(16);
        clock.tick();
        assertFalse(clock.fired(MusicEvent.Type.DROP), "detected mid-beat: waits for the beat");

        advance(16);
        clock.tick();
        assertFalse(clock.fired(MusicEvent.Type.DROP));

        beats.beatCount++;
        advance(16);
        clock.tick();
        assertTrue(clock.fired(MusicEvent.Type.DROP), "rises on the beat");

        advance(16);
        clock.tick();
        assertFalse(clock.fired(MusicEvent.Type.DROP), "for one tick only");
    }

    @Test
    void withoutATempoLockTheFlagRisesAtOnce() {
        beats.confidence = 0.1f;
        music.emit(MusicEvent.Type.TRACK_CHANGE);
        clock.tick();
        assertTrue(clock.fired(MusicEvent.Type.TRACK_CHANGE));
    }

    @Test
    void withNoTempoYetTheFlagRisesAtOnce() {
        beats.bpm = Double.NaN;
        music.emit(MusicEvent.Type.MUSIC_START);
        clock.tick();
        assertTrue(clock.fired(MusicEvent.Type.MUSIC_START));
    }

    @Test
    void withNoBeatClockTheFlagRisesAtOnce() {
        MusicClock unsnapped = new MusicClock(music, null, nanos::get);
        music.emit(MusicEvent.Type.DROP);
        unsnapped.tick();
        assertTrue(unsnapped.fired(MusicEvent.Type.DROP));
    }

    @Test
    void aFlagNeverWaitsLongerThanTheMaximum() {
        music.emit(MusicEvent.Type.BREAKDOWN_START);
        clock.tick();
        advance((long) (MusicClock.SNAP_MAX_WAIT_SECONDS * 1000) - 10);
        clock.tick();
        assertFalse(clock.fired(MusicEvent.Type.BREAKDOWN_START));
        advance(10);
        clock.tick();
        assertTrue(clock.fired(MusicEvent.Type.BREAKDOWN_START), "no beat came: rises anyway");
    }

    @Test
    void eventsWaitingTogetherRiseTogether() {
        music.emit(MusicEvent.Type.SECTION_CHANGE);
        music.emit(MusicEvent.Type.BREAKDOWN_START);
        clock.tick();
        beats.beatCount++;
        clock.tick();
        assertTrue(clock.fired(MusicEvent.Type.SECTION_CHANGE));
        assertTrue(clock.fired(MusicEvent.Type.BREAKDOWN_START));
        assertFalse(clock.fired(MusicEvent.Type.DROP));
    }

    @Test
    void secondsSinceCountsFromDetectionNotFromTheBeat() {
        assertEquals(MusicClock.NEVER, clock.secondsSince(MusicEvent.Type.DROP), "before the first drop");

        music.emit(MusicEvent.Type.DROP);
        clock.tick();
        advance(300);
        beats.beatCount++;
        clock.tick();
        assertTrue(clock.fired(MusicEvent.Type.DROP));
        assertEquals(0.3, clock.secondsSince(MusicEvent.Type.DROP), 1e-9);

        advance(1700);
        assertEquals(2.0, clock.secondsSince(MusicEvent.Type.DROP), 1e-9);
    }

    @Test
    void remembersTheLastEvent() {
        assertNull(clock.lastEvent());
        music.emit(MusicEvent.Type.SECTION_CHANGE);
        music.emit(MusicEvent.Type.DROP);
        clock.tick();
        assertSame(MusicEvent.Type.DROP, clock.lastEvent());
    }
}
