export const SCRIPT_HELP: { section: string; items: { name: string; desc: string }[] }[] = [
  {
    section: 'Variables',
    items: [
      { name: 't',       desc: 'elapsed seconds since start' },
      { name: 'TWO_PI',  desc: '2π ≈ 6.283' },
    ],
  },
  {
    section: 'Wave helpers — return [0, 1]',
    items: [
      { name: 'sine(hz)',         desc: 'smooth sine wave' },
      { name: 'cosine(hz)',       desc: 'smooth cosine wave' },
      { name: 'saw(hz)',          desc: 'sawtooth ramp 0→1' },
      { name: 'tri(hz)',          desc: 'triangle 0→1→0' },
      { name: 'pulse(hz, duty)',  desc: 'square wave; duty 0–1 e.g. 0.5' },
      { name: 'phase(hz)',        desc: 'raw angular phase in radians' },
    ],
  },
  {
    section: 'Tempo — locked to the predicted beat',
    items: [
      { name: 'beatPulse()',          desc: '1 exactly on each beat, decaying; fades when the beat is lost' },
      { name: 'beatPulse(sharpness)', desc: 'as beatPulse(), higher = snappier (default 6)' },
      { name: 'beatPhase()',          desc: '0 on the beat, rising to 1 before the next' },
      { name: 'beatRamp(beats)',      desc: 'ramp 0→1 every n beats; beatRamp(4) once per bar' },
      { name: 'beatSine(beats)',      desc: 'smooth wave every n beats, 1 on the beat' },
      { name: 'beatCount()',          desc: 'beats so far; beatCount() % 4 == 0 every 4th beat' },
      { name: 'kick()',               desc: 'kick drum strength [0, 1], decaying' },
      { name: 'bpm()',                desc: 'tempo in BPM; 0 until locked on (~3 s)' },
      { name: 'beatConfidence()',     desc: 'confidence [0, 1] in the tempo' },
    ],
  },
  {
    section: 'Music — levels [0, 1], smoothed',
    items: [
      { name: 'music.intensity()',  desc: 'loudness vs the music\'s own range: ~1 in the main body, low in breakdowns' },
      { name: 'music.bassLevel()',  desc: 'level below 150 Hz (a level, not a hit — see kick())' },
      { name: 'music.brightness()', desc: 'dull 0 → bright 1 (spectral centroid)' },
      { name: 'music.noisiness()',  desc: 'tones ≈ 0, noise ≈ 1; rises with risers and sweeps' },
      { name: 'music.busyness()',   desc: 'onsets per second, 8/s = 1' },
      { name: 'music.kickRate()',   desc: 'kicks per second, 2.5/s = 1' },
      { name: 'music.low() / mid() / high()', desc: 'share of energy <250 Hz / 250 Hz–4 kHz / >4 kHz; they sum to 1' },
      { name: 'music.arousal()',    desc: 'energy; 0.5 neutral' },
      { name: 'music.valence()',    desc: 'weak mood hint (major/minor, brightness); 0.5 neutral' },
      { name: 'music.levelDb()',    desc: 'level in dBFS, about −120 to 0' },
      { name: 'music.keyTonic()',   desc: 'key: 0 = C … 11 = B; −1 while unknown (first ~3 s)' },
      { name: 'music.keyMajor()',   desc: 'true for a major key' },
      { name: 'music.keyConfidence()', desc: 'confidence [0, 1] in the key; 0 while unknown' },
    ],
  },
  {
    section: 'Music — sections',
    items: [
      { name: 'music.groove()',      desc: 'true in the main body of the music' },
      { name: 'music.breakdown()',   desc: 'true while the kick has dropped out' },
      { name: 'music.buildup()',     desc: 'true while tension builds in a breakdown' },
      { name: 'music.silent()',      desc: 'true after 1.5 s below −60 dBFS' },
      { name: 'music.sectionTime()', desc: 'seconds in the current section; music.sectionTime() > 30 fires once a groove has run 30 s' },
      { name: 'music.novelty()',     desc: 'how different the last 4 s sound; rises before a section change (fires around 1.2–1.5)' },
    ],
  },
  {
    section: 'Music — events: a flag for triggers, seconds-since for animations',
    items: [
      { name: 'music.drop()',        desc: 'true for one tick when the bass comes back after a breakdown, on the beat' },
      { name: 'music.breakdownStart() / buildupStart()', desc: 'true for one tick as a breakdown / build-up begins' },
      { name: 'music.sectionChange() / trackChange()',   desc: 'true for one tick when the music changes markedly / a new track starts' },
      { name: 'music.musicStart() / silenceStart()',     desc: 'true for one tick when sound starts / stops' },
      { name: 'music.sinceDrop()',   desc: 'seconds since the last drop was detected; huge before the first' },
      { name: 'music.sinceBreakdownStart() / sinceBuildupStart() / sinceSectionChange() / sinceTrackChange() / sinceMusicStart() / sinceSilenceStart()', desc: 'the same for each other event' },
      { name: 'Math.exp(-2 * music.sinceDrop())',        desc: 'example: a zoom punch that decays after each drop' },
      { name: 'music.sinceTrackChange() < 4 ? 1 : 0',    desc: 'example: a 4-second glow after a track change' },
    ],
  },
  {
    section: 'Random',
    items: [
      { name: 'random()',        desc: 'uniform random value in [0, 1)' },
      { name: 'random(lo, hi)',  desc: 'uniform random value in [lo, hi)' },
    ],
  },
  {
    section: 'Script state — ephemeral, resets on restart, not saved with configs',
    items: [
      { name: 'state.get(key, default)',  desc: 'per-binding value; default if unset' },
      { name: 'state.set(key, value)',    desc: 'store a per-binding value; returns it, so it composes in an expression' },
      { name: 'global.get(key, default)', desc: 'value shared across every binding' },
      { name: 'global.set(key, value)',   desc: 'store a shared value; returns it, same as state.set' },
    ],
  },
  {
    section: 'Also in scope',
    items: [
      { name: 'Math.*', desc: 'sin, cos, abs, min, max, pow, sqrt…' },
    ],
  },
];
