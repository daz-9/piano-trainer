package dev.daz.pianotrainer.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import dev.daz.pianotrainer.score.NoteEvent
import dev.daz.pianotrainer.score.NoteVisualDuration
import dev.daz.pianotrainer.score.StaffClef

internal data class SheetMusicPalette(
    val background: Color,
    val ink: Color,
    val staffLine: Color,
    val barLine: Color,
    val label: Color,
    val dynamics: Color,
    val fingeringDefault: Color,
    val pedal: Color,
    val noteCompleted: Color,
    val noteExpected: Color,
    val noteCorrect: Color,
    val noteWrong: Color,
    val playheadBg: Color,
    val loopPendingFill: Color,
    val loopPendingBorder: Color,
    val loopActiveFill: Color,
    val loopActiveBorder: Color,
)

// Real printed sheet-music paper palette
internal val LightSheetPalette = SheetMusicPalette(
    background = Color(0xFFFAF8F3),
    ink = Color(0xFF181A1F),
    staffLine = Color(0xFF2D3138),
    barLine = Color(0xFF181A1F),
    label = Color(0xFF5C626E),
    dynamics = Color(0xFF22262E),
    fingeringDefault = Color(0xFF2A2E36),
    pedal = Color(0xFF242830),
    noteCompleted = Color(0xFF9AA2AE),
    noteExpected = Color(0xFF1D6FE0),
    noteCorrect = Color(0xFF1E9E5A),
    noteWrong = Color(0xFFD93838),
    playheadBg = Color(0x181D6FE0),
    loopPendingFill = Color(0x2BE6A817),
    loopPendingBorder = Color(0xFFC98A00),
    loopActiveFill = Color(0x181E9E5A),
    loopActiveBorder = Color(0xFF1E9E5A),
)

// Low-glare dark slate music-stand palette for dim rooms
internal val DarkSheetPalette = SheetMusicPalette(
    background = Color(0xFF141820),
    ink = Color(0xFFECEFF4),
    staffLine = Color(0xFF6B7485),
    barLine = Color(0xFFB8C0CE),
    label = Color(0xFF9AA3B2),
    dynamics = Color(0xFFD8DEE9),
    fingeringDefault = Color(0xFFC8D0DE),
    pedal = Color(0xFFD0D6E2),
    noteCompleted = Color(0xFF5D6676),
    noteExpected = Color(0xFF66B2FF),
    noteCorrect = Color(0xFF4CD68A),
    noteWrong = Color(0xFFFF6B6B),
    playheadBg = Color(0x2866B2FF),
    loopPendingFill = Color(0x30F0C35E),
    loopPendingBorder = Color(0xFFF0C35E),
    loopActiveFill = Color(0x224CD68A),
    loopActiveBorder = Color(0xFF4CD68A),
)

// Bravura SMuFL codepoints
internal object Smufl {
    const val TREBLE_CLEF = "\uE050"
    const val BASS_CLEF = "\uE062"
    const val FLAT = "\uE260"
    const val NATURAL = "\uE261"
    const val SHARP = "\uE262"
    const val REST_WHOLE = "\uE4E3"
    const val REST_HALF = "\uE4E4"
    const val REST_QUARTER = "\uE4E5"
    const val REST_EIGHTH = "\uE4E6"
    const val REST_SIXTEENTH = "\uE4E7"
    const val PEDAL_DOWN = "\uE650"
    const val PEDAL_UP = "\uE655"
    const val ACCENT_ABOVE = "\uE4A0"
    const val ACCENT_BELOW = "\uE4A1"
    const val FERMATA_ABOVE = "\uE4C0"
    const val FERMATA_BELOW = "\uE4C1"
    const val ORNAMENT_TRILL = "\uE566"
    const val ORNAMENT_MORDENT = "\uE56C"
}

internal data class NoteHitTarget(
    val noteEvent: NoteEvent,
    val center: Offset,
    val radius: Float,
)

internal data class CurveAnchor(
    val clef: StaffClef,
    val pitch: Int,
    val x: Float,
    val y: Float,
    val above: Boolean,
    val tieStart: Boolean,
    val slurStart: Boolean,
    val slurEnd: Boolean,
)

internal data class StemAnchor(
    val stepIndex: Int,
    val clef: StaffClef,
    val x: Float,
    val stemX: Float,
    val noteY: Float,
    val stemUp: Boolean,
    val beatBucket: Int,
    val duration: NoteVisualDuration,
    val color: Color,
    val triplet: Boolean = false,
)

internal fun Color.toArgb(): Int = android.graphics.Color.argb(
    (alpha * 255).toInt(),
    (red * 255).toInt(),
    (green * 255).toInt(),
    (blue * 255).toInt(),
)
