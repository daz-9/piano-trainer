# piano-trainer

A non-gamified, Kotlin-first Android piano learning app focused on **Bluetooth LE MIDI** (with **USB MIDI** support), designed and tested with a **Roland FP-10** and a **Samsung Galaxy Tab S9 FE+ (SM-X610)**.

> **Note:** This app is designed for **tablets in landscape mode** (`2560×1600`) and has **not** been tested on phones.

- **MIDI only** — no microphone/audio input listening (`RECORD_AUDIO` is never requested).
- **No gamification** — calm, honest, distraction-free practice.
- **No falling-note bars** — stationary white-paper (or optional dark-paper) grand-staff sheet music (`Bravura` SMuFL) with live right/wrong MIDI feedback.
- **Primary transport:** Bluetooth LE MIDI (secondary: USB MIDI), locked to `sensorLandscape` so rotating/resizing never drops your BLE connection.

## Highlights
- **Sheet-Music Practice:** Grand staff with rhythmic beat spacing, per-staff rest planning, pickup/anacrusis measures, beaming, triplets, mid-measure accidentals, `8va`/`8vb` brackets, ties/slurs, dynamics, hairpins (`<`/`>` from MusicXML/MuseScore or inferred from MIDI velocity ramps), collision-free sustain pedal (`Ped.`/`*`), DP auto-fingering for `.mid`, and long-press fingering overrides (`1`–`5`).
- **Practice Tools:** Wait-for-note mode, written repeat barline (`|: :|`) & volta (`1.`, `2.`) unrolling, toggleable note-duration tracking (CC 64 sustain aware), minimum hit velocity cutoff, Simple Mode (sheet only), Dark Sheet mode, multi-bar Repeat loops, hand separation (Both / Right / Left + split point), Tempo Guide with woodblock click & millisecond timing/hold readouts, direct top-bar Play/Stop.
- **Sheet-Music Gestures:**
  - **Single tap** on a measure — jump directly to that bar (or select start/end bars while in Repeat mode)
  - **Double tap** anywhere on the sheet — open **Quick Settings** (hands, tempo, play, simple mode, dark sheet, auto-fingering, repeat, reset)
  - **Triple tap** on a measure — start **Repeat bar selection** right on that bar
  - **Long press** on any note — edit or clear its fingering (`1`–`5`)
- **Built-in Audio & MIDI Out:** Categorized Instrument Voice modal (`VoicePickerSheet`) with swappable pure-Kotlin stereo synth engines (**Acoustic Piano:** MDA Piano 15-keygroup samples, pfsynth Salamander 64-partial model, Grand, Felt; **Organ:** Cathedral Pipe Organ, 9-drawbar Tonewheel B3 + rotary) with **Freeverb** room reverb toggle and one-tap chord audition, plus direct MIDI output back to the FP-10 (`Out: FP-10`).
- **Themes & Appearance:** Material 3 Expressive (`M3E`) with **System / Dark / Light** modes, 5 color palettes (`Slate`, `Sage`, `Amber`, `Plum`, and Android 12+ `Dynamic` Material You), plus an independent Dark Sheet toggle, all accessed via the **Settings gear icon**.
- **Library, Formats & Recordings:** M3E score library with search, sorting (`Recent` / `Title` / `BPM` / `Key`), nested folders, non-destructive score rename, direct import of **`.mid`/`.midi`**, **MusicXML (`.musicxml`/`.xml`/`.mxl`)**, and **MuseScore (`.mscz`/`.mscx`)**, Android **"Open with Piano Trainer"** & Share integration, SMF Type 0 recording/playback/export, and persistent Practice Insights (incl. chord-spread / RH–LH sync timing & cross-piece summary) + offline Practice Coach.

## Screenshots

| Full Practice View | Simple Mode (Sheet Only) |
|---|---|
| ![Full Practice View](docs/screenshots/practice-full.png) | ![Simple Mode](docs/screenshots/practice-simple.png) |

![Score Library](docs/screenshots/score-library.png)

See [AGENTS.md](AGENTS.md) for architecture, device facts, Roland FP-10 BLE-MIDI notes, and engineering rules.
See [docs/architecture.md](docs/architecture.md) for the complete file-by-file codebase map, data flows, and invariants.
See [docs/roadmap.md](docs/roadmap.md) for the full implemented feature list and remaining roadmap.
See [docs/file-formats.md](docs/file-formats.md) for supported MIDI, MusicXML, and MuseScore formats.
See [docs/fdroid.md](docs/fdroid.md) for F-Droid packaging notes.

## License
- App source code: **GNU General Public License v3.0 (GPL-3.0)** — see [LICENSE](LICENSE).
- Bundled `Bravura.otf` music font: **SIL Open Font License 1.1** (Copyright © Steinberg Media Technologies GmbH) — see [OFL.txt](app/src/main/assets/fonts/OFL.txt).
- Bundled synth ports & data (`app/src/main/assets/synth/`): **mda Piano** (MIT, Paul Kellett / M.I. Hollemans), **pfsynth** Salamander patch (MIT, John O'Laughlin), and **Freeverb** (Public Domain) — see [LICENSES.txt](app/src/main/assets/synth/LICENSES.txt).
- Key dependencies: `dev.atsushieno:ktmidi` (MIT), AndroidX / Jetpack Compose / Material 3 / Kotlin Coroutines (Apache 2.0).
