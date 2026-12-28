package io.github.duckasteroid.cthugha.mcp;

import com.asteroid.duck.opengl.util.audio.music.MusicEvent;
import com.asteroid.duck.opengl.util.audio.music.MusicState;
import io.github.duckasteroid.cthugha.display.BeatClock;
import io.github.duckasteroid.cthugha.display.MusicClock;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A snapshot of the audio analysis an agent sees through MCP's {@code audio_state} tool and
 * alongside each {@code screenshot}: the {@link BeatClock}'s tempo and beat, and the
 * {@link MusicClock}'s levels, key, section and last event.
 */
public final class AudioState {

    private AudioState() {
    }

    /** The current values; a clock that is null (audio not started yet) is reported as {@code available: false}. */
    public static Map<String, Object> of(BeatClock beats, MusicClock music) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("available", beats != null && music != null);
        if (beats != null) {
            double bpm = beats.bpm();
            m.put("bpm", Double.isNaN(bpm) ? null : round(bpm));
            m.put("beatConfidence", round(beats.confidence()));
            m.put("beatPhase", round(beats.beatPhase()));
            m.put("beatCount", beats.beatCount());
            m.put("beatPulse", round(beats.beatPulse()));
            m.put("kick", round(beats.kickStrength()));
        }
        if (music != null) {
            MusicState s = music.state();
            m.put("silent", s.silent());
            m.put("levelDb", round(s.levelDb()));
            m.put("intensity", round(s.intensity()));
            m.put("bass", round(s.bass()));
            m.put("brightness", round(s.brightness()));
            m.put("noisiness", round(s.noisiness()));
            m.put("busyness", round(s.busyness()));
            m.put("kickRate", round(s.kickRate()));
            m.put("low", round(s.low()));
            m.put("mid", round(s.mid()));
            m.put("high", round(s.high()));
            m.put("key", s.key() == null ? null : s.key().toString());
            m.put("keyConfidence", round(s.keyConfidence()));
            m.put("arousal", round(s.arousal()));
            m.put("valence", round(s.valence()));
            m.put("section", s.section() == null ? null : s.section().name().toLowerCase());
            m.put("sectionTime", round(Math.max(0, s.time() - s.sectionStart())));
            m.put("novelty", round(s.novelty()));
            MusicEvent.Type last = music.lastEvent();
            m.put("lastEvent", last == null ? null : last.name().toLowerCase());
            m.put("sinceLastEvent", last == null ? null : round(music.secondsSince(last)));
        }
        return m;
    }

    private static double round(double v) {
        return Math.round(v * 1000) / 1000.0;
    }
}
