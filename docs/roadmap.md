# Piano Trainer — Documentation & Roadmap

Non-gamified, Kotlin-first, MIDI-only (BLE-MIDI primary + USB MIDI), tested on **Roland FP-10** and **Samsung Galaxy Tab S9 FE+ (SM-X610, `2560×1600 @ 60 Hz`)**.

---

## Implemented Features

### MIDI Transport & Hardware
- **BLE-MIDI & USB MIDI** (`MidiConnectionManager`) — in-app BLE-MIDI scanner/connector with auto-reconnect, USB MIDI hot-plug (`MidiManager.DeviceCallback`), Running Status, Note-On velocity `0` as Note-Off, CC 64 sustain pedal, system real-time filtering, raw MIDI debug log, and clean disconnect handling.
- **MIDI Output to Piano** — `openInputPort(0)` sends live Note-On/Off + panic All Notes Off (CC 123 / CC 64 = 0) so both Tempo Guide and saved Takes can play back through the **FP-10 speakers** (`Out: FP-10`) or the tablet (`Out: Tablet`).
- **Live 88-key Visualizer** (`PianoKeyboardView`) — velocity-colored active keys and sustain indicator.

### Score Library, Formats & Organization
- **M3E Score Library** (`ScoreLibraryScreen`) with search and nested virtual folders (`FolderTree` / `FolderRepository`: create, nest, move scores in/out, delete).
- **Non-destructive Score Rename** — tap the score title (`Title ✎`) in the practice screen to override its display title without touching the underlying file.
- **Importers** — Standard MIDI Files (`.mid` / `.midi`, Type 0 & 1 via `ktmidi:0.12.0`), MusicXML (`.musicxml` / `.xml`), and compressed MusicXML (`.mxl`). Handles cross-track time/key signature deduplication and CC 64 sustain pedal parsing.
- **Track & Hand Assignment** (`TrackAssignmentSheet`) — assign each track to Right Hand, Left Hand, Both (with configurable split point), or Mute.

### Sheet-Music Rendering & Engraving
- **Stationary white-paper grand staff** (`SheetMusicView`, `#FAF8F3`) inside a dark-first landscape music-stand layout (`FLAG_KEEP_SCREEN_ON`).
- **Bundled Bravura SMuFL font** (`Bravura.otf`, SIL OFL) for clefs, noteheads, accidentals (including mid-measure natural signs and barline resets), rests, and pedal marks.
- **Dynamic staff layout & cross-staff cleffing** — `NotationMapper.chooseClef(pitch, hand)` moves extreme LH/RH notes onto the opposite staff without breaking logical hand filtering; `SystemVerticalLayout.compute` grows row height dynamically so high/low ledger lines never clip.
- **Automatic `8va` / `8vb` octave brackets** (`NotationMapper.planOctavaShifts`).
- **Eighth/sixteenth beaming & triplet detection** — time-signature-aware beat grouping with `3` numerals on triplet beams (eighth & quarter triplets).
- **Duration-aware inline rests** (whole, half, quarter, eighth, sixteenth).
- **Mid-piece key & time signature changes** rendered inline at the measure where they occur.
- **MusicXML ties, slurs & dynamics** (`p`, `mf`, `f`, etc.), **hairpin wedges** (`<` / `>`), and **sustain pedal markings** (`Ped.` / `*`).
- **Fingering** — MusicXML `<fingering>` support, visual-only DP **Auto-Fingering** overlay for `.mid` files (does not reset jumps, repeats, or hand filters), and **long-press any note** to edit/clear `1`–`5` overrides persisted per score.

### Practice Engine, Audio & Insights
- **Wait-for-note verification** with calm right/wrong visual feedback and held-key protection so newly held notes from the previous chord don't trigger false errors.
- **Simple Mode** — hides both the bottom piano keyboard and sustain strip for maximum sheet-music focus.
- **Multi-bar Repeat Selection** — toggle Repeat, highlight start/end bars, confirm loop; tap any bar outside Repeat mode to jump directly.
- **Tempo Guide** — speed slider (`25%`–`120%`), visual beat pulse, optional woodblock **Click**, and plain **RhythmTracker** readout (`Timing: +12 ms · ok / early / late`, ±85 ms on-time window).
- **Direct Top-Bar Play / ■ Stop** — play/stop scores straight from the top bar without opening `Tools`.
- **Built-in Pure-Kotlin Piano Synth** (`SimplePianoSynth`, 24-voice, `44.1 kHz`) with persisted **`Grand` / `Felt`** voice toggle (`Grand` default: 6 partials, subtle unison string detune, crisper attack, longer bass decay).
- **MIDI Recording & Takes** (`RecordingsSheet`) — record SMF Type 0 takes (`yyyy-MM-ddTHH-mm-ssZ_ScoreName.mid`), rename, export, delete, and preview with synced piano visualization + Tablet/FP-10 audio output.
- **Practice Insights & Offline Coach** (`PracticeInsights`, `PracticeHistoryRepository`, `PracticeCoach`, `TroubleSpotsSheet`) — persistent per-score mistake/hesitation history and 1-tap drill prescriptions.
- **Adaptive launcher icon** and layered `BackHandler` navigation (back returns up the stack instead of killing the app).

---

## Remaining Roadmap (Most → Least Impactful)

1. **Cross-piece Insights & chord-spread / RH–LH sync timing** — aggregate recurring weaknesses across all pieces (key signatures, bass-clef ledger lines, wide leaps, LH vs RH asymmetry) and measure millisecond gap between the first and last note of simultaneous chords using `timestampNanos`.
2. **Score Library sort options** — sort by recently practiced, BPM, or key in `ScoreLibraryScreen`.
3. **Live free-play chord & interval detector** — quiet readout ("what chord am I holding?").
4. **Scales, arpeggios & chord drills** — configurable root, mode, octave range, and hands.
5. **Drag-and-drop folders** — optional upgrade on top of `⋮ → Move to folder…`.
6. **Real SoundFont (`.sf2`) playback** — low priority now that the `Grand` synth and **Out: FP-10** MIDI output both work.
7. **Direct MuseScore `.mscz` import** — low priority (MuseScore already exports `.mxl` / `.musicxml` / `.mid`).
8. **Optional BYO-key LLM summary** — only if conversational natural-language tips are ever wanted (sends compact JSON stats only).

---

## Build & Maintenance
- **R8 Release Build** — `isMinifyEnabled = true`, `isShrinkResources = true`, tuned `app/proguard-rules.pro`.
- **CI Hygiene** — GitHub Actions bumped to Node 24-native majors (`actions/checkout@v7`, `actions/setup-java@v6`, `gradle/actions/setup-gradle@v6`, `actions/upload-artifact@v7`).
- **M3E 1.5.0 Deprecations** — migrated bottom sheets to `rememberBottomSheetState` and sliders to `SliderState`.
