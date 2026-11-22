package io.github.duckasteroid.cthugha.binding;

import com.asteroid.duck.opengl.util.audio.music.Key;
import com.asteroid.duck.opengl.util.audio.music.MusicEvent;
import com.asteroid.duck.opengl.util.audio.music.MusicState;
import com.asteroid.duck.opengl.util.audio.music.Section;
import com.asteroid.duck.opengl.util.timer.StaticClock;
import io.github.duckasteroid.cthugha.display.MusicClock;
import io.github.duckasteroid.cthugha.params.ParamNode;
import io.github.duckasteroid.cthugha.params.action.AbstractAction;
import io.github.duckasteroid.cthugha.params.action.ActionContext;
import io.github.duckasteroid.cthugha.params.values.DoubleParameter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MusicScriptHelpersTest {

    private static final class FakeMusic implements MusicClock.Source {
        final Deque<MusicEvent> events = new ArrayDeque<>();
        MusicState state = MusicState.INITIAL;

        @Override public MusicState state() { return state; }
        @Override public MusicEvent pollEvent() { return events.poll(); }
    }

    private static class Root extends ParamNode {
        final DoubleParameter value = new DoubleParameter("value", 0.0, 1.0, 0.0);
        final AtomicInteger pings = new AtomicInteger();
        final AbstractAction ping = new AbstractAction("Ping", ctx -> pings.incrementAndGet());

        Root() {
            super("Root");
            addChild(value);
            addChild(ping);
        }
    }

    private static final ActionContext CTX = new ActionContext() {
        @Override public void notify(String message) { }
        @Override public Random rng() { return new Random(1); }
    };

    private final AtomicLong nanos = new AtomicLong();

    @AfterEach
    void clearContext() {
        ScriptHelpers.setContext(null, null, null);
    }

    /** A music clock with no beat clock, so event flags rise on the tick they are drained. */
    private MusicClock music(FakeMusic source) {
        MusicClock clock = new MusicClock(source, null, nanos::get);
        ScriptHelpers.setContext(null, clock, new Random(1));
        return clock;
    }

    private static double evaluate(String script) {
        Root root = new Root();
        ContinuousBinding binding = new ContinuousBinding("b", "value", script, new HashMap<>());
        binding.init(new StaticClock(0.0, 0.0), root, null);
        binding.tick();
        return root.value.value;
    }

    private static MusicState state(Key key, Section section, double time, double sectionStart) {
        return new MusicState(time, -12, false, 0.8f, 0.6f, 0.4f, 0.2f, 0.5f, 0.85f, 0.5f, 0.3f, 0.2f,
                key, 0.72f, 0.65f, 0.45f, section, sectionStart, 1.3f);
    }

    @Test
    void levelsAndKeyReadTheLatestState() {
        FakeMusic source = new FakeMusic();
        source.state = state(new Key(9, false), Section.GROOVE, 50, 40);
        music(source);

        assertEquals(0.8, evaluate("music.intensity()"), 1e-6);
        assertEquals(0.6, evaluate("music.bassLevel()"), 1e-6);
        assertEquals(0.4, evaluate("music.brightness()"), 1e-6);
        assertEquals(0.2, evaluate("music.noisiness()"), 1e-6);
        assertEquals(0.5, evaluate("music.busyness()"), 1e-6);
        assertEquals(0.85, evaluate("music.kickRate()"), 1e-6);
        assertEquals(1.0, evaluate("music.low() + music.mid() + music.high()"), 1e-6);
        assertEquals(0.65, evaluate("music.arousal()"), 1e-6);
        assertEquals(0.45, evaluate("music.valence()"), 1e-6);
        assertEquals(0.12, evaluate("-music.levelDb() / 100"), 1e-6);
        assertEquals(0.9, evaluate("music.keyTonic() / 10.0"), 1e-9);
        assertEquals(0.0, evaluate("music.keyMajor() ? 1 : 0"), 1e-9);
        assertEquals(0.72, evaluate("music.keyConfidence()"), 1e-6);
    }

    @Test
    void sectionsReadAsBooleansWithTimeAndNovelty() {
        FakeMusic source = new FakeMusic();
        source.state = state(null, Section.BREAKDOWN, 50, 40);
        music(source);

        assertEquals(1.0, evaluate("music.breakdown() ? 1 : 0"), 1e-9);
        assertEquals(0.0, evaluate("music.groove() || music.buildup() || music.silent() ? 1 : 0"), 1e-9);
        assertEquals(0.1, evaluate("music.sectionTime() / 100"), 1e-9);
        assertEquals(1.3 / 1.5, evaluate("Math.min(1, music.novelty() / 1.5)"), 1e-6);
    }

    @Test
    void anUnknownKeyIsMinusOneWithNoConfidence() {
        FakeMusic source = new FakeMusic();
        source.state = state(null, Section.GROOVE, 0, 0);
        music(source);

        assertEquals(1.0, evaluate("music.keyTonic() == -1 && !music.keyMajor() && music.keyConfidence() == 0 ? 1 : 0"), 1e-9);
    }

    @Test
    void beforeAudioEverythingIsTheInitialState() {
        assertEquals(1.0, evaluate("music.silent() ? 1 : 0"), 1e-9);
        assertEquals(0.5, evaluate("music.arousal()"), 1e-6);
        assertEquals(0.5, evaluate("music.valence()"), 1e-6);
        assertEquals(0.0, evaluate("music.intensity()"), 1e-9);
        assertEquals(1.0, evaluate("music.keyTonic() == -1 ? 1 : 0"), 1e-9);
        assertEquals(0.0, evaluate("music.drop() ? 1 : 0"), 1e-9);
        assertEquals(0.0, evaluate("Math.exp(-2 * music.sinceDrop())"), 1e-9);
    }

    @Test
    void twoTriggersOnADropEachFireOncePerDrop() {
        FakeMusic source = new FakeMusic();
        MusicClock clock = music(source);
        Root root = new Root();
        BindingSystem bindings = new BindingSystem();
        root.addChild(bindings);
        bindings.init(new StaticClock(0.0, 0.0), root, CTX);
        bindings.addEdgeTriggered("music.drop()", "Ping", 0.0, "");
        bindings.addEdgeTriggered("music.drop()", "Ping", 0.0, "");

        clock.tick();
        bindings.tick();
        assertEquals(0, root.pings.get(), "no drop yet");

        source.events.add(new MusicEvent(MusicEvent.Type.DROP, 0, Section.GROOVE));
        clock.tick();
        bindings.tick();
        assertEquals(2, root.pings.get(), "each trigger fired once");

        clock.tick();
        bindings.tick();
        assertEquals(2, root.pings.get(), "the flag lasts one tick");
    }

    @Test
    void sinceShapesAnAnimationAfterTheEvent() {
        FakeMusic source = new FakeMusic();
        MusicClock clock = music(source);
        source.events.add(new MusicEvent(MusicEvent.Type.DROP, 0, Section.GROOVE));
        source.events.add(new MusicEvent(MusicEvent.Type.TRACK_CHANGE, 0, Section.GROOVE));
        clock.tick();
        nanos.addAndGet(500_000_000L);

        assertEquals(Math.exp(-1), evaluate("Math.exp(-2 * music.sinceDrop())"), 1e-9);
        assertEquals(1.0, evaluate("music.sinceTrackChange() < 4 ? 1 : 0"), 1e-9);
    }
}
