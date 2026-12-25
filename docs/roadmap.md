# Piano Trainer — Remaining Roadmap

Non-gamified, Kotlin-first, MIDI-only (BLE-MIDI primary + USB MIDI), tested on Roland FP-10 + SM-X610 (`2560×1600`).

> All MVP features are already built and running in-place on-device (`pm install -r` with persistent `ANDROID_DEBUG_KEYSTORE_B64`).

---

## Phase A — Sheet-Music Engraving Quality *(Highest daily impact)*
1. **Bundled SMuFL music font (e.g., Bravura)** — razor-sharp clefs, accidentals, rests, and dynamics independent of Android's system Unicode font.
2. **Eighth/sixteenth note beaming** — connect consecutive short notes within the same beat/hand cleanly instead of individual flags.
3. **Inline quarter / eighth rest glyphs** — replace generic half-rest step bars with true rhythmic rest values.
4. **Mid-piece key & time signature changes** — render inline cautionary/change signatures at the measure where they occur.
5. **MusicXML ties, slurs & dynamics** (`p`, `mf`, `f`) — extend `MusicXmlImporter` + `ScoreModels` to parse and draw them cleanly.

## Phase B — Practice Depth
1. **Tap any bar to jump directly** — outside of Repeat mode, tapping a measure moves the playhead straight there.
2. **Visual metronome** — quiet beat pulse in the top bar (optional click sound toggle off by default).
3. **Tempo-mode rhythm accuracy** — optionally measure early/on-time/late hits against the guided playhead (plain `ms` / beat summary, no score/streaks).
4. **Auto-fingering heuristic fallback** for `.mid` files — DP cost model minimizing hand jumps, awkward stretches, and thumb-on-black-key placements.
5. **Tap-to-edit fingering** — override or add `1`–`5` on any note, persisted per score.

## Phase C — Persistent Insights & Practice Coach (Phase 2)
1. **Persistent on-device history** (`practice_history.json`) — keep mistakes, hesitation, and practiced bars across sessions.
2. **Cross-piece pattern summary** — surface systemic weaknesses (key signatures, bass-clef ledger lines, wide leaps, LH vs RH asymmetry).
3. **Chord-spread & RH/LH sync timing** — measure millisecond gap between the first and last note of simultaneous chords using `timestampNanos`.

## Phase D — Library & Takes Quality-of-Life
1. **Rename saved Takes** inside `RecordingsSheet`.
2. **Built-in MIDI preview / playback** for saved Takes (highlight notes on the 88-key visualizer / sheet, or optional MIDI output back to the FP-10).
3. **Search & sort** in the Score Library (title, recently practiced, BPM, key).
4. **Drag-and-drop folders** (optional upgrade on top of the `⋮ → Move to folder…` menu).

## Phase E — Optional / Post-MVP
1. **Scales, arpeggios & chord drills** — configurable root, mode, octave range, and hands.
2. **Live chord & interval detector** — quiet free-play readout ("what chord am I holding?").
3. **Direct MuseScore `.mscz` import** — low priority (MuseScore already exports `.mxl` / `.musicxml` / `.mid`).
4. **Optional BYO-key LLM summary** — only if conversational natural-language tips are ever wanted (sends compact JSON stats only).

## Maintenance & CI Hygiene
1. Suppress `compileSdk = 37` warning in `gradle.properties` (`android.suppressUnsupportedCompileSdk=37.0`).
2. Update GitHub Actions (`actions/checkout`, `actions/setup-java@v5`, `actions/upload-artifact`, `gradle/actions/setup-gradle`) to clear Node 20 deprecation warnings.
3. Replace deprecated `rememberModalBottomSheetState` calls with `rememberBottomSheetState` for Compose Material 3 `1.5.0`.
4. Release build profile (R8 + Compose optimizations) for maximum smoothness.
