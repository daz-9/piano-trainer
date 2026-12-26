# Piano Trainer — Architecture & Codebase Map

Concise map of every package, key symbol, data flow, and invariant so future agents and contributors can jump straight to the right file without reading the whole codebase.

---

## 1. End-to-End Data Flows

### Score Import & Rendering Pipeline
```text
File / content:// URI (in-app picker or Android ACTION_VIEW / ACTION_SEND)
  └─ ScoreRepository.importFromUri()  [auto-detects format by ext or magic bytes/ZIP]
       ├─ MidiFileImporter.import()      (.mid / .midi via ktmidi; CC64 pedals; velocity-ramp hairpins)
       ├─ MusicXmlImporter.import()      (.mxl / .musicxml / .xml; measures, ties, slurs, dynamics, wedges, pedals, articulations, repeats/voltas)
       └─ MuseScoreImporter.import()     (.mscz / .mscx; MuseScore 3 & 4 native XML)
            └─ Score (ScoreModels.kt)
                 └─ NotationMapper.prepare(score, trackAssignments, splitPoint)
                      └─ PreparedScore (List<PracticeStep>, List<MeasureInfo>)
                           ├─ PracticeEngine  (wait-for-note state, hand filter, measure loop, held-key protection)
                           └─ SheetMusicView  (4-bar systems, Bravura SMuFL Canvas, MeasureRestPlanner, chord offsets, gestures)
```

### Live MIDI Input & Audio Output Pipeline
```text
Roland FP-10 (BLE-MIDI GATT or USB MIDI)
  └─ MidiConnectionManager
       ├─ Input: openOutputPort(0) -> MidiMessageParser -> SharedFlow<MidiEvent> + StateFlow activeNotes / sustainPedal
       │    └─ PracticeScreen LaunchedEffect(engine, midiManager) -> PracticeSessionCoordinator:
       │         ├─ MidiRecorder.record(event)
       │         ├─ Velocity cutoff check (event.velocity < currentMinHitVelocity -> ignored on sheet)
       │         ├─ PracticeEngine.onNoteOn / onNoteOff
       │         ├─ RhythmTracker.recordHit (in Tempo Guide mode)
       │         └─ PracticeInsightsTracker -> PracticeHistoryRepository
       └─ Output: openInputPort(0) -> sendNoteOn / sendNoteOff / sendAllNotesOff (Out: FP-10)
                  or SimplePianoSynth (AudioTrack 44.1 kHz, Grand / Felt voice, woodblock click)
```

---

## 2. Package & File Map (`app/src/main/kotlin/dev/daz/pianotrainer/`)

### Root
- **`MainActivity.kt`** — Single-activity host (`sensorLandscape`, `configChanges`, `singleTop`). Owns `MidiConnectionManager`, `ScoreRepository`, `ScorePrefsRepository`, `FolderRepository`; handles `ACTION_VIEW` / `ACTION_SEND` intents; hosts `PianoTrainerTheme`, layered `BackHandler`, `ScoreLibraryScreen`, `PracticeScreen`, `MidiConnectionSheet`, and `GlobalSettingsSheet`.

### `midi/`
- **`MidiEvent.kt`** — `MidiEvent` sealed hierarchy (`NoteOn`, `NoteOff`, `ControlChange`), `MidiConstants` (BLE-MIDI UUIDs, `noteName`, `isBlackKey`).
- **`MidiMessageParser.kt`** — Pure-Kotlin stateful MIDI 1.0 byte-stream parser (Running Status, Note-On vel 0 → Note-Off, multi-message packets, SysEx & real-time 0xF8–0xFF filtering).
- **`MidiConnectionManager.kt`** — Unified BLE-MIDI (`BluetoothLeScanner` + `openBluetoothDevice`) & USB MIDI (`DeviceCallback`) manager, auto-reconnect, live `activeNotes` / `sustainPedal`, and MIDI output (`openInputPort(0)`, `sendNoteOn/Off`, `sendAllNotesOff`).
- **`MidiRecorder.kt`** — Records live `MidiEvent` streams into Standard MIDI File Type 0 (`yyyy-MM-ddTHH-mm-ssZ_ScoreName.mid`).
- **`MidiRecordingRepository.kt`** — Stores, lists, renames, loads bytes, exports, and deletes saved `.mid` takes in `filesDir/recordings/`.

### `audio/`
- **`SimplePianoSynth.kt`** — Pure-Kotlin 24-voice polyphonic additive synth (`PianoSynthCore` + `AudioTrack` host), `PianoVoice` (`GRAND` default, `FELT`), plus `playClick(accent)` woodblock metronome.

### `score/`
- **`ScoreModels.kt`** — Format-agnostic models: `Score`, `ScorePart`, `NoteEvent` (pitch, tick, ms, fingering, tie/slur, staccato/accent/fermata), `TempoMap`, `TimeSigChange`, `KeySigChange`, `DynamicMarking`, `PedalMarking`, `HairpinMarking`, `MeasureBoundary`, `MeasureRepeatInfo`, `HandAssignment`.
- **`MidiFileImporter.kt`** — Parses `.mid`/`.midi` via `ktmidi:0.12.0`, deduplicates time/key sigs across tracks, parses CC 64 pedals, and infers `<`/`>` hairpins from monotonic velocity ramps (`inferHairpinsFromVelocity`).
- **`MusicXmlImporter.kt`** — Parses `.musicxml`/`.xml`/`.mxl` (ZIP): staff assignments, `<backup>`/`<forward>`, chords, exact `MeasureBoundary` (pickup bars), fingerings, ties/slurs, dynamics, pedals, wedges, articulations, repeat barlines & volta endings.
- **`MuseScoreImporter.kt`** — Parses `.mscz` (ZIP) & `.mscx` (MuseScore 3 & 4): exact MIDI pitches, multi-voice measures, pickup `len`, tuplets, fingerings, ties/slurs, dynamics, hairpins, pedals, articulations, repeat barlines & voltas.
- **`NotationModel.kt`** — `NotationMapper` (`prepare`, `spellPitch`, mid-measure accidental tracking, `chooseClef` cross-staff logic, `computeChordNoteheadOffsets`, `planOctavaShifts`), `NoteDurationClassifier` (incl. triplets), `MeasureRestPlanner` (per-staff gap rests + MuseScore gate snapping), `SystemVerticalLayout` (dynamic row height).
- **`PracticeEngine.kt`** — Non-gamified wait-for-note state machine: step progression, hand filtering (`BOTH`/`RIGHT`/`LEFT`), manual A–B measure loops, written repeat barline (`|: :|`) & `1.`/`2.` volta unrolling (`advanceForPlayback`), held-key protection, jump/reset.
- **`PracticeSessionCoordinator.kt`** — Pure-Kotlin coordinator extracted from `PracticeScreen`: processes live MIDI events (velocity cutoff, duration/sustain tracking, rhythm tracking, insights) and applies visual-only fingering overlays (`applyFingeringOverlays`) without mutating `PracticeEngine`.
- **`ChordDetector.kt`** — Pure-Kotlin live free-play interval and chord detector (root-position tie-breaking, slash inversions, compound intervals).
- **`DrillGenerator.kt`** — Pure-Kotlin generator for scales, arpeggios, and diatonic triad drills (outputs standard `Score`).
- **`AutoFingering.kt`** — Pure-Kotlin DP auto-fingering heuristic for `.mid` files. **Visual-only** via `AutoFingering.overlayFor(score)` so toggling it never resets `PracticeEngine`.
- **`RhythmTracker.kt`** — Tempo-mode onset delta tracker (`RhythmTracker`, `±85 ms` on-time window) and note-duration hold tracker (`DurationTracker`, CC 64 sustain aware, ignores `<60 ms` and `>4×` outliers).
- **`PracticeInsights.kt` & `PracticeHistoryRepository.kt` & `PracticeCoach.kt`** — Tracks per-score mistakes/hesitation, persists `practice_history.json`, and generates offline diagnoses + 1-tap drill prescriptions.
- **`ScoreRepository.kt`** — Manages `filesDir/scores/`, format auto-detection (extension + magic bytes/ZIP peek), and non-destructive title overrides.
- **`ScorePrefsRepository.kt`** — SharedPreferences for per-score prefs (track assignments, split point, tempo %, fingering overrides, title overrides, last opened timestamp) and global prefs (`simple_mode`, `piano_voice`, `theme_mode`, `theme_palette`, `dark_sheet_music`, `min_hit_velocity`, `duration_tracking`, `library_sort`).
- **`FolderTree.kt` & `FolderRepository.kt`** — Pure-Kotlin virtual nested folder tree + JSON persistence.
- **`SampleScore.kt`** — Built-in "Ode to Joy" sample score.

### `ui/`
- **`AppTheme.kt`** — `ThemeMode` (`SYSTEM`, `DARK`, `LIGHT`), `ThemePalette` (`SLATE`, `SAGE`, `AMBER`, `PLUM`, `DYNAMIC`), and `PianoTrainerTheme`.
- **`ScoreLibraryScreen.kt`**, **`ScoreLibraryCards.kt`**, **`FolderDialogs.kt`**, & **`DrillsDialog.kt`** — M3E landscape library grid (with drag-and-drop folder moving), search/sort, card components (`FolderCard`, `ScoreCard`, `BreadcrumbChip`, `MidiStatusPill`), nested folder dialogs, and configurable drill generator dialog.
- **`PracticeScreen.kt`** — Practice screen state, live MIDI collector delegating to `PracticeSessionCoordinator`, Tempo Guide playback coroutine, audio/MIDI-out routing, and modal sheets/dialogs.
- **`PracticeChrome.kt`** — Extracted UI chrome for `PracticeScreen`: `PracticeTopBar`, `PracticeTempoBar`, `PracticeBottomReadout` (with live `ChordDetector` readout), `FingeringEditorDialog`, `RenameScoreDialog`, `QuickPracticeSettingsDialog`.
- **`SheetMusicView.kt`**, **`SheetMusicDrawing.kt`**, & **`SheetMusicStyle.kt`** — Stationary 4-measure grand-staff `Canvas` renderer (`Bravura.otf` SMuFL) split into composable/gestures (`SheetMusicView`), `DrawScope` engraving helpers (`SheetMusicDrawing`), and palettes/SMuFL constants/anchor models (`SheetMusicStyle`).
- **`PianoKeyboardView.kt`** — Interactive 88-key visualizer with velocity coloring & expected-note highlights.
- **`GlobalSettingsSheet.kt`** — Global settings bottom sheet (Minimum Hit Velocity cutoff slider, Note Duration Tracking toggle, Appearance mode, M3E palettes, White/Dark Sheet Paper) plus `SettingsGearButton`.
- **`PracticeToolsSheet.kt`**, **`TrackAssignmentSheet.kt`**, **`TroubleSpotsSheet.kt`**, **`RecordingsSheet.kt`**, **`MidiConnectionSheet.kt`** — Secondary modal bottom sheets.

---

## 3. "Where to Edit" Quick Lookup

| Task | Files to Touch |
|---|---|
| Add a new global setting | `ScorePrefsRepository.kt` → `MainActivity.kt` → `GlobalSettingsSheet.kt` (+ `PracticeScreen.kt` if live) |
| Add a new MusicXML / MuseScore notation element | `ScoreModels.kt` → `MusicXmlImporter.kt` + `MuseScoreImporter.kt` → `SheetMusicView.kt` + unit tests |
| Change sheet-music engraving or layout | `NotationModel.kt` (pure geometry/layout) + `SheetMusicDrawing.kt` (Canvas drawing) + `SheetMusicStyle.kt` (palettes/SMuFL) |
| Change sheet-music tap/press gestures | `SheetMusicView.kt` (`detectTapGestures` in `GrandStaffSystemRow`) + `PracticeScreen.kt` |
| Change wait-for-note / loop / hand rules | `PracticeEngine.kt` + `PracticeEngineTest.kt` |
| Change MIDI parsing or BLE/USB transport | `MidiMessageParser.kt` / `MidiConnectionManager.kt` |
| Change built-in audio synth or metronome | `SimplePianoSynth.kt` + `SimplePianoSynthTest.kt` |
| Add a new file extension / "Open With" type | `AndroidManifest.xml` + `ScoreRepository.kt` (`detectExtension` / `parseBytes`) |
| Bump app version / cut a GitHub Release | `app/build.gradle.kts` (`versionCode`, `versionName`) → commit → `git tag -a vX.Y.Z` → `git push origin vX.Y.Z` |

---

## 4. Critical Invariants & Gotchas

1. **Never rebuild `PracticeEngine` for visual-only toggles:** `AutoFingering` and `fingeringOverrides` are applied as display overlays via `PracticeSessionCoordinator.applyFingeringOverlays(...)` in `PracticeScreen.kt` (`displaySteps`), NOT baked into `PreparedScore`, so toggling them never resets jumps, active Repeat loops, or hand filters.
2. **Use `rememberUpdatedState` inside `LaunchedEffect(engine, midiManager)`:** Live settings like `minHitVelocity` must be read through `rememberUpdatedState` so changing a slider never restarts the MIDI collector.
3. **Android MIDI port naming is inverted from intuition:** `openOutputPort(0)` reads MIDI *from* the keyboard; `openInputPort(0)` sends MIDI *to* the keyboard's speakers.
4. **Material 3 `1.5.0` APIs (zero deprecation warnings):**
   - Use `rememberBottomSheetState(initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded))` (not `rememberModalBottomSheetState`).
   - Use `Slider(state = sliderState, onValueChange = { sliderState.value = it; ... })` with `SliderState(value = ..., trackRange = ...)` (parameter is **`trackRange`**, not `valueRange`).
5. **BLE-MIDI survival across rotation & incoming intents:** `MainActivity` is locked to `sensorLandscape` with `configChanges="orientation|screenSize|screenLayout|smallestScreenSize|keyboardHidden"` and `launchMode="singleTop"`.
6. **In-place APK updates only:** Always install with `pm install -r` (never `pm uninstall`) using the persistent debug keystore secret (`ANDROID_DEBUG_KEYSTORE_B64`), so user imports, folders, takes, and prefs survive upgrades.
7. **Unit tests (`app/src/test/`):** 17 JUnit4 suites cover MIDI parsing/recording, all 3 importers, notation/rests/offsets/accidentals/`8va`, practice engine, `PracticeSessionCoordinator`, chord detector, drill generator, auto-fingering, folders, insights, coach, rhythm tracker, and piano synth. Run in CI via `gradle :app:testDebugUnitTest :app:assembleDebug --no-daemon` (~1m15s).
