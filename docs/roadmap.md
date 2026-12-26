# Piano Trainer — Documentation & Roadmap

Non-gamified, Kotlin-first, MIDI-only (BLE-MIDI primary + USB MIDI), tested on **Roland FP-10** and **Samsung Galaxy Tab S9 FE+ (SM-X610, `2560×1600 @ 60 Hz`)**.

> See [docs/architecture.md](architecture.md) for the full file-by-file codebase map and invariants.

---

## Implemented Features (through `v0.4.2`)

### MIDI Transport, Input & Hardware
- **BLE-MIDI & USB MIDI** (`MidiConnectionManager`) — in-app BLE-MIDI scanner/connector with auto-reconnect, USB MIDI hot-plug, Running Status, Note-On velocity `0` as Note-Off, CC 64 sustain pedal, system real-time filtering, raw MIDI debug log, and `sensorLandscape` + `configChanges` orientation lock so rotation never drops BLE.
- **Minimum Hit Velocity Cutoff** (`GlobalSettingsSheet`) — configurable `1`–`64` slider to ignore accidental light key brushes on weighted keyboards.
- **MIDI Output to Piano** — `openInputPort(0)` sends live Note-On/Off + All Notes Off (CC 123 / CC 64 = 0) so both Tempo Guide and saved Takes can play through the **FP-10 speakers** (`Out: FP-10`) or the tablet (`Out: Tablet`).
- **Live 88-key Visualizer** (`PianoKeyboardView`) — velocity-colored active keys and sustain indicator.

### Score Library, Formats & Organization
- **M3E Score Library** (`ScoreLibraryScreen` / `ScoreLibraryCards`) with search, sorting (`Recent` / `Title` / `BPM` / `Key`), nested virtual folders (`FolderTree` / `FolderRepository`), **long-press drag-and-drop moving** of scores into folders, and non-destructive score rename (`Title ✎`).
- **Importers** — Standard MIDI Files (`.mid`/`.midi`), MusicXML (`.musicxml`/`.xml`), compressed MusicXML (`.mxl`), and direct **MuseScore (`.mscz`/`.mscx`, v3 & v4)** with magic-byte/ZIP auto-detection.
- **Android "Open With" & Share Integration** — `ACTION_VIEW` + `ACTION_SEND` (`singleTop`) opens `.mid`, `.mxl`, `.musicxml`, `.xml`, `.mscz`, `.mscx` directly into practice.
- **Track & Hand Assignment** (`TrackAssignmentSheet`) — Right Hand, Left Hand, Both (with split point), or Mute.

### Sheet-Music Rendering & Engraving
- **Stationary white-paper (or optional dark-paper) grand staff** (`SheetMusicView`, `Bravura.otf` SMuFL) inside a landscape music-stand layout (`FLAG_KEEP_SCREEN_ON`).
- **Rhythmic beat spacing, per-staff rest planning (`MeasureRestPlanner`), & pickup/anacrusis measures** (`MeasureBoundary`), plus empty-measure preservation.
- **Dynamic staff layout & cross-staff cleffing** (`NotationMapper.chooseClef`, `SystemVerticalLayout.compute`), **second-interval chord notehead offsetting** (`computeChordNoteheadOffsets`), and automatic **`8va` / `8vb`** octave brackets.
- **Eighth/sixteenth beaming & triplet detection** (`3` numerals), mid-measure accidental tracking + natural signs, mid-piece key/time signature changes.
- **Expressive markings** — ties, slurs, dynamics, **staccato dots, accents (`>`), fermatas (`𝄐`)**, **multi-voice per-voice stem directions, cue-sized slashed grace notes, trill (`tr`) & mordent ornaments**, **hairpin wedges** (`<`/`>` from MusicXML/MuseScore or inferred from MIDI velocity ramps), collision-free **sustain pedal markings** (`Ped.`/`*`), and **repeat barlines (`|: :|`) + volta ending brackets (`1.`, `2.`)**.
- **Fingering** — MusicXML & MuseScore fingerings, visual-only DP **Auto-Fingering** overlay for `.mid`, and **long-press any note** to edit/clear `1`–`5` overrides persisted per score.

### Practice Engine, Gestures, Audio & Themes
- **Wait-for-note verification** with held-key protection, **written repeat barline (`|: :|`) & volta (`1.`, `2.`) unrolling** in both Wait-for-Note and Tempo Guide, toggleable **Note Duration Tracking** (respecting CC 64 sustain pedal), Simple Mode (hides piano + sustain strip), multi-bar manual Repeat loops, Tempo Guide (`25%`–`120%`, visual beat pulse, woodblock **Click**, `RhythmTracker` timing readout), and direct top-bar **Play / ■ Stop**.
- **Settings Gear Icon (`SettingsGearButton`)** — opens **Global Settings** (`GlobalSettingsSheet`) from the Score Library top bar, Score Viewer top bar, and Quick Settings header.
- **Sheet-Music Gestures** — **Single tap** = jump to measure (or pick loop bars), **Double tap** = Quick Settings popup, **Triple tap** = start Repeat bar selection on that bar, **Long press** = edit note fingering.
- **Pure-Kotlin polyphonic piano synth** (`SimplePianoSynth`, 24-voice, `44.1 kHz`) with persisted **`Grand` / `Felt`** voices, stiff-string inharmonicity, per-partial decay, continuous unison detuning, velocity-mapped brightness, filtered hammer transient, and soundboard LP warmth.
- **Themes & Appearance** (`AppTheme`, `GlobalSettingsSheet`) — `System` / `Dark` / `Light` modes, 5 M3E palettes (`Slate`, `Sage`, `Amber`, `Plum`, Android 12+ `Dynamic`), plus independent White/Dark Sheet Paper toggle.
- **MIDI Recording & Takes** (`RecordingsSheet`) — record SMF Type 0 takes (`yyyy-MM-ddTHH-mm-ssZ_ScoreName.mid`), rename, export, delete, and preview with synced keyboard + Tablet/FP-10 audio.
- **Live free-play chord & interval detector** (`ChordDetector` in `PracticeBottomReadout`) — quiet real-time readout with root-position tie-breaking and slash inversions.
- **Scales, arpeggios & diatonic triad drills** (`DrillGenerator` + `DrillsDialog`) — configurable root, mode, octave range, and hands (RH / LH / Both).
- **Practice Insights & Offline Coach** (`PracticeInsights`, `PracticeHistoryRepository`, `PracticeCoach`, `TroubleSpotsSheet`) — includes **chord-spread & RH–LH sync timing (`ms`)** and an **Across All Pieces** cross-piece summary.

---

## Remaining Roadmap

1. **Real SoundFont (`.sf2`) playback & optional BYO-key LLM tips** — low priority.
2. **Compose UI / instrumentation tests** — optional polish.
