# VJ
> Workflow: perform a track, following its structure as it plays.

You can't react within a beat by calling tools, so build the moment-to-moment reaction into the
app, and use your own turns for bigger moves between sections.

1. **Prepare**: read `Feedback/Preferences`; look (`screenshot`) and listen (`audio_state`: tempo,
   intensity, section). If the person named the track or style, use it.
2. **Wire the reaction in** (topic `motion`):
   - animations on the beat and levels, e.g. `beatPulse()` on `Tab/Translate Source/Pulse/Amount`,
     `music.intensity()` on `Render/Speed` or a wave's zoom;
   - triggers on events, e.g. `music.drop()` → `Images/Random`, `kick()` → a flash, with cooldowns.
3. **Follow the structure**: loop on
   `wait_for(kinds: ["music", "feedback"], types: ["breakdown_start", "buildup_start", "drop", "track_change"], timeout: 120, since: <next>)`,
   passing each answer's `next` as the following call's `since` so nothing is missed.
   - Build-up: raise energy step by step (Speed, Pulse, Softening a little lower).
   - Drop: the big change (a new table or palette, more waves), on the event.
   - Breakdown: strip back (calmer table, longer trails, fewer waves).
   - Track change: a new look; consider loading a saved config that suits it.
   - A timeout with no event: small variations so it doesn't go stale.
4. **Watch the person**: a `feedback` event outranks your plan.
5. At the end, offer to save the looks that worked, with notes naming the track or style.
