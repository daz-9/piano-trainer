# AGENTS.md — `piano-trainer`

A **non-gamified, Kotlin-first Android piano learning app** built around **real MIDI keyboard input** (primary focus: **Bluetooth LE MIDI**; secondary: **USB MIDI**), tested on a **Roland FP-10** and a **Samsung Galaxy Tab S9 FE+ (SM-X610)**.

> **New to this codebase?** Read [docs/architecture.md](docs/architecture.md) first — it maps every file, data flow, "where to edit" lookup, and M3/MIDI/Compose invariant so you don't have to scan the whole repo.

---

## 1. Product Philosophy & Scope

- **Non-gamified:** No streaks, XP, hearts, badges, confetti, leaderboards, or guilt mechanics. Focus on calm, accurate, distraction-free practice (clear notation/feedback, slow-down/looping, hand separation, tempo control, wait-for-note mode, honest error reporting).
- **MIDI only — NO microphone/audio input:** We do **not** listen to acoustic input via mic (`RECORD_AUDIO` must NOT be requested). All note/pedal detection comes exclusively from **MIDI** (`android.media.midi`).
- **Primary transport: Bluetooth LE MIDI (BLE-MIDI).** Secondary transport: **USB MIDI** (class-compliant USB host). Both feed into a single unified MIDI abstraction layer.
- **Language:** **Kotlin** wherever possible (UI, state, MIDI layer, music theory, exercise engine, persistence). Avoid C++/NDK unless a measured latency issue genuinely requires it.
- **UI stack (planned):** Jetpack Compose + **Material 3 Expressive (`M3E`, `material3:1.5.0`)**, dark-first, high-contrast landscape music-stand layout (`FLAG_KEEP_SCREEN_ON`).
- **Selected MIDI & core libraries (locked in):**
  - **BLE-MIDI & USB MIDI transport:** Native Android `android.media.midi` (`MidiManager` + `BluetoothLeScanner` → `openBluetoothDevice(...)`, `MidiManager.DeviceCallback` for USB hot-plug). Skip third-party BLE/USB drivers (`kshoji/*`, JUCE).
  - **SMF (`.mid`) parsing & MIDI data model:** `dev.atsushieno:ktmidi:0.12.0` (Maven Central, Kotlin Multiplatform).
  - **Reactive event stream:** `kotlinx-coroutines-android` (`StateFlow` / `SharedFlow`).

### MVP Scope (Locked In)
1. **MIDI Connection & Live Monitor** — In-app BLE-MIDI scanner/connector (Roland FP-10) with auto-reconnect, USB MIDI hot-plug, live 88-key visualizer (velocity + CC 64 sustain pedal), and toggleable raw MIDI debug view.
2. **Score Library & Sheet-Music Practice** — **M3E** score selection menu, import **`.mid`/`.midi`** and **MusicXML (`.musicxml`/`.xml`/`.mxl`)** files (MuseScore and other web sources; see [docs/file-formats.md](docs/file-formats.md)), **render real sheet music (grand staff) with fingering numbers (`1`–`5`)**, verify live MIDI playing against the score, and show **clear visual feedback when notes are played right or wrong** (hand separation L/R/Both, slow-down tempo control, A–B section looping, wait-for-note mode).
3. **Music-Stand Visual Style** — Stationary white-paper sheet music (`#FAF8F3`) inside a dark-first landscape tablet layout (`2560×1600`, `FLAG_KEEP_SCREEN_ON`).

*Explicitly NOT planned soon:* **Falling-note / piano-roll bars.** Focus on **real sheet music notation** and accurate right/wrong visual feedback.
*Deferred / post-MVP:* Cross-piece insights & chord-spread timing, library sort options, scales/arpeggios/chords drills, live chord detector, drag-and-drop folders.
*Completed post-MVP highlights:* DP auto-fingering overlay + long-press fingering edits, Bravura SMuFL engraving (beaming, triplets, rests, `8va`/`8vb`, ties/slurs, hairpins, sustain pedal), built-in `Grand`/`Felt` piano synth + FP-10 MIDI output, RhythmTracker + woodblock click, MIDI take recording/playback/export, persistent Insights & offline Practice Coach, nested folders, non-destructive score rename, Simple Mode. See [docs/roadmap.md](docs/roadmap.md).

---

## 2. Verified Target Device & Environment Facts

Do not guess or re-verify these unless targeting a different device:

- **Tablet:** Samsung Galaxy Tab S9 FE+ (`SM-X610`, Wi-Fi)
- **SoC / GPU:** Exynos 1380 (`aarch64`), ARM Mali-G68 MC5, 8 GB RAM
- **Display:** 12.4", `2560×1600 @ 60 Hz` (`ro.sf.lcd_density=340` DPI) — plenty of room for grand staff + keyboard visualizer + controls in landscape
- **OS:** Android 16 (API 36), One UI
- **Verified Android hardware/software features (via `rish`):**
  - `android.hardware.bluetooth`
  - `android.hardware.bluetooth_le`
  - `android.software.midi`
  - `android.hardware.usb.host`
  - `android.hardware.usb.accessory`
- **Privileged shell in Termux:** `rish -c '...'` is available for installing APKs (`pm install`), launching/stopping the app, and pulling logs (`logcat`).
- **Reference piano:** **Roland FP-10** (88-key PHA-4 Standard, supports both **Bluetooth LE MIDI** and **USB-B to USB-C MIDI**).

### Roland FP-10 / Android BLE-MIDI Notes
- The FP-10 does **not** use classic Bluetooth SPP; it uses standard **BLE-MIDI** (MIDI over GATT, service UUID `03B80E5A-EDE8-4B33-A751-6CE34EC4C700`, characteristic `7772E5DB-3868-4112-A1A9-F2669D106BF3`).
- On Android, pair/connect BLE-MIDI **inside the app** via `BluetoothLeScanner` + `MidiManager.openBluetoothDevice(...)` rather than relying on Android's system Bluetooth Settings pairing screen (which often fails or doesn't expose BLE-MIDI devices reliably).
- Android 12+ (API 31+) runtime permissions for BLE scanning/connecting:
  - `BLUETOOTH_SCAN` (with `usesPermissionFlags="neverForLocation"` when location isn't needed)
  - `BLUETOOTH_CONNECT`
- Always request **high-priority / low-latency** GATT connection behavior where possible, and handle **auto-reconnect** and clean `MidiDevice.close()` on lifecycle/disconnect so the FP-10 doesn't stay stuck connected.
- Handle **MIDI Running Status**, **Note On with velocity 0** (treated as Note Off), **Sustain Pedal (CC 64)**, and **USB hot-plug** (`MidiManager.DeviceCallback`).
- Remember **Active Sensing (0xFE)** / **Clock (0xF8)** system real-time bytes: ignore/filter them cleanly before note parsing.
- **Keep screen awake** (`FLAG_KEEP_SCREEN_ON`) during active practice sessions.

---

## 3. Repository Layout

```text
piano-trainer/
├── AGENTS.md                # Product rules, device facts, hard constraints
├── README.md                # Public overview, screenshots, gestures, license
├── LICENSE                  # GNU GPL v3.0
├── .github/workflows/       # CI (fast Debug on push; R8 Release + GitHub Release on v* tags)
├── docs/
│   ├── architecture.md      # Full codebase map, data flows, invariants & gotchas
│   ├── file-formats.md      # MIDI / MusicXML / MuseScore format notes
│   ├── roadmap.md           # Implemented feature inventory & remaining roadmap
│   └── screenshots/         # Status-bar-free tablet screenshots
└── app/
    ├── build.gradle.kts     # AGP 9.1.0, Compose M3E 1.5.0, ktmidi 0.12.0, R8 release config
    ├── proguard-rules.pro   # R8 keep rules
    └── src/
        ├── main/
        │   ├── AndroidManifest.xml       # sensorLandscape, configChanges, ACTION_VIEW/SEND filters
        │   ├── assets/fonts/Bravura.otf  # Bundled SMuFL music font (+ OFL.txt)
        │   └── kotlin/dev/daz/pianotrainer/  # MainActivity, midi/, audio/, score/, ui/
        └── test/kotlin/dev/daz/pianotrainer/ # 14 JUnit4 unit test suites
```

See [docs/architecture.md](docs/architecture.md) for the full file-by-file breakdown and "Where to Edit" table.

---

## 4. Build & Deployment Workflow

This Termux environment has `openjdk-17` (`17.0.21.1`), `openjdk-21` (`21.0.13.1`, current default), and `kotlin` (`2.5.0` / `kotlinc`) installed locally for fast pure-Kotlin checks and unit tests. It does **not** have Gradle or the Android SDK/build-tools installed locally. Two supported build paths:

1. **GitHub Actions (recommended):**
   - `ubuntu-latest`, `actions/checkout@v7`, `actions/setup-java@v6` (Temurin JDK 17), `gradle/actions/setup-gradle@v6`, `actions/upload-artifact@v7`.
   - Every `push` / `pull_request` runs combined `:app:testDebugUnitTest :app:assembleDebug` (~1m15s) for fast iteration.
   - Pushing a `v*` tag (or manual `workflow_dispatch` with `build_release=true`) builds the R8 Release APK (`~3.7 MB`) and auto-publishes a GitHub Release on tags.
   - Pull on tablet with `gh run download` into `$TMPDIR` and install in place via `rish -c 'pm install -r ...'`.
2. **Local on-device Termux build (optional):**
   - Install `gradle`, `aapt2`, `d8`, `apksigner`, `android-tools` via `pkg`, plus Android SDK `platforms;android-36` and `build-tools`. (`openjdk-17`, `openjdk-21`, and `kotlin` are already installed.)
   - Heavier on tablet RAM/storage and slower than CI, especially for Jetpack Compose / AGP.

---

## 5. Hard Rules for Agents

1. **Never request `RECORD_AUDIO`** or add microphone pitch detection. MIDI input only.
2. **Never add gamification** (no XP, streaks, hearts, scores-as-confetti, or nagging notifications).
3. **Treat BLE-MIDI as the first-class transport** and USB MIDI as a peer sharing the exact same `MidiEvent` stream/interface.
4. **Always filter/handle MIDI edge cases:** Note-On velocity 0 = Note-Off, Running Status, multi-message packets, CC64 sustain pedal, system real-time bytes (0xF8–0xFF), and abrupt disconnects.
5. **Check permissions cleanly for API 31–36** (`BLUETOOTH_SCAN` with `neverForLocation`, `BLUETOOTH_CONNECT`, graceful denial states).
6. **Keep secrets, keystores, and build artifacts out of git.** (CI uses `ANDROID_DEBUG_KEYSTORE_B64` secret so every build has a stable signature — always install updates with `pm install -r`, never `pm uninstall`, so imported scores are preserved.)
7. **Always verify before claiming success:** compile/build check, unit tests on MIDI parsing & music theory, and real-device test notes against the Roland FP-10.
