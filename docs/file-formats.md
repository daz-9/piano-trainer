# Import File Formats (MuseScore & Web Sources)

Reference notes for importing piano scores into `piano-trainer`.

## MVP — Standard MIDI Files (`.mid` / `.midi`)
Parsed with `dev.atsushieno:ktmidi:0.12.0`.

- **SMF Type 1 (multi-track)** — Most common from **MuseScore** and modern notation editors.
  - Track 0 often holds only meta events (tempo map, time signature, key signature, title) with zero notes — ignore empty tracks in hand assignment UI.
  - Piano scores usually have 2+ note tracks (Treble/RH, Bass/LH, sometimes extra voice tracks).
  - Let the user explicitly assign each note track to **Right Hand**, **Left Hand**, **Both/Reference**, or **Mute** (with sensible defaults from track name/pitch range).
- **SMF Type 0 (single-track)** — Common on older MIDI archive sites.
  - All notes share one track; separate hands by **MIDI channel** if multiple channels are present, otherwise offer an adjustable **split point** (default `C4` / MIDI `60`).
- **Tempo & meter changes** — Scores from MuseScore frequently contain mid-piece `Set Tempo` (`0xFF 0x51`) and `Time Signature` (`0xFF 0x58`) meta events. Build a tick-to-millisecond tempo map instead of assuming a single constant BPM.
- **MIDI quirks to handle on import:**
  - `Note On` with velocity `0` must be treated as `Note Off`.
  - Orphaned `Note On` without matching `Note Off` (close cleanly at end of track).
  - Overlapping same-pitch notes on the same track (match FIFO or per-channel).
  - Sustain pedal (`CC 64`), soft pedal (`CC 67`), and sostenuto (`CC 66`) — preserve for optional visual indicator.
  - Leading silence / pickup measures (anacrusis) — display measure numbers cleanly when possible.
  - Non-piano / percussion channel (`channel 9` / GM drum track) — detect and exclude or label clearly so full-band MIDI files don't pollute piano practice.
  - Variable TPQN (ticks per quarter note, e.g., `480`, `960`, `192`).
  - Corrupt or non-standard metadata text encoding (UTF-8 / Latin-1 fallback).
- **Android import mechanism:** Use Storage Access Framework (`ActivityResultContracts.OpenDocument`) with MIME types `audio/midi`, `audio/x-midi`, and fallback `*/*` (because Android browsers/file managers frequently tag `.mid` downloads inconsistently, e.g., `application/octet-stream`). Copy imported files into app-internal storage (`context.filesDir/scores/`) so access persists without holding fragile URI permissions.

## Planned / Future Formats (Keep Architecture Ready)
Keep an internal score data model (`Score`, `ScorePart`, `NoteEvent`, `TempoChange`, `TimeSigChange`) decoupled from `ktmidi` so additional importers plug in later:

- **MusicXML (`.musicxml`, `.xml`, compressed `.mxl`)**
  - Supported by MuseScore, IMSLP community transcriptions, Flat, Noteflight, etc.
  - `.mxl` is a ZIP archive containing `META-INF/container.xml` pointing to the root MusicXML score file.
  - Carries explicit **staff numbers (RH=1, LH=2)**, **key signatures**, **enharmonic spellings**, **fingerings**, **ties**, **slurs**, and **dynamics** that raw MIDI loses.
- **MuseScore Native (`.mscz`, `.mscx`)**
  - `.mscz` is a ZIP containing the XML `.mscx` score. Low priority — most users can export `.mid` or `.mxl` from MuseScore, and `.mscz` schema changes across MuseScore major versions (3 vs 4).

## Visual Presentation for Score Practice
**Falling-note / piano-roll bars are NOT planned soon.** The core UX is **real sheet music (grand staff)** with live MIDI verification and clear right/wrong visual feedback.

For `.mid` files (where enharmonic spelling, beams, and ties aren't explicitly stored):
- Quantize note start ticks and durations into musical beats/measures using the file's TPQN, `Time Signature`, and `Set Tempo` map.
- Use `Key Signature` (`0xFF 0x59`) meta events when present to infer sharp/flat spelling cleanly; fall back to sensible chromatic defaults otherwise.
- Assign staves via explicit user track mapping (SMF Type 1) or channel/split-point (SMF Type 0).
- Render notes on a clean grand staff (treble + bass clefs, ledger lines, accidentals, barlines, playhead/cursor, and per-note correct/wrong/expected visual feedback).
- Adding **MusicXML (`.musicxml` / `.mxl`)** later plugs into the same `Score` model to provide exact engraved spelling, beams, slurs, ties, and fingerings.
