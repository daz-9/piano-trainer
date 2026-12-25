# piano-trainer

A non-gamified, Kotlin-first Android piano learning app focused on **Bluetooth LE MIDI** (with **USB MIDI** support), designed and tested with a **Roland FP-10** and a **Samsung Galaxy Tab S9 FE+ (SM-X610)**.

> **Note:** This app is designed for **tablets in landscape mode** (`2560×1600`) and has **not** been tested on phones.

- **MIDI only** — no microphone/audio input listening (`RECORD_AUDIO` is never requested).
- **No gamification** — calm, honest, distraction-free practice.
- **No falling-note bars** — stationary white-paper grand-staff sheet music (`Bravura` SMuFL) with live right/wrong MIDI feedback.
- **Primary transport:** Bluetooth LE MIDI (secondary: USB MIDI).

## Highlights
- **Sheet-Music Practice:** Grand staff with beaming, triplets, rests, mid-measure accidentals, `8va`/`8vb` brackets, ties/slurs, dynamics, hairpins (`<`/`>`), sustain pedal (`Ped.`/`*`), DP auto-fingering for `.mid`, and long-press fingering overrides (`1`–`5`).
- **Practice Tools:** Wait-for-note mode, Simple Mode, tap-to-jump, multi-bar Repeat loops, hand separation (L/R/Both + split point), Tempo Guide with woodblock click & timing readout, direct top-bar Play/Stop.
- **Built-in Audio & MIDI Out:** Pure-Kotlin 24-voice piano synth (`Grand` / `Felt` voices) plus direct MIDI output back to the FP-10 (`Out: FP-10`).
- **Library & Recordings:** M3E score library with search, nested folders, non-destructive score rename, `.mid`/`.musicxml`/`.mxl` import, SMF Type 0 recording/playback/export, and persistent Practice Insights + offline Practice Coach.

## Screenshots

| Full Practice View | Simple Mode (Sheet Only) |
|---|---|
| ![Full Practice View](docs/screenshots/practice-full.png) | ![Simple Mode](docs/screenshots/practice-simple.png) |

![Score Library](docs/screenshots/score-library.png)

See [AGENTS.md](AGENTS.md) for architecture, device facts, Roland FP-10 BLE-MIDI notes, and engineering rules.
See [docs/roadmap.md](docs/roadmap.md) for the full implemented feature list and remaining roadmap.
See [docs/file-formats.md](docs/file-formats.md) for supported MIDI and MusicXML formats.

## License
- App source code: **GNU General Public License v3.0 (GPL-3.0)** — see [LICENSE](LICENSE).
- Bundled `Bravura.otf` music font: **SIL Open Font License 1.1** (Copyright © Steinberg Media Technologies GmbH) — see [OFL.txt](app/src/main/assets/fonts/OFL.txt).
- Key dependencies: `dev.atsushieno:ktmidi` (MIT), AndroidX / Jetpack Compose / Material 3 / Kotlin Coroutines (Apache 2.0).
