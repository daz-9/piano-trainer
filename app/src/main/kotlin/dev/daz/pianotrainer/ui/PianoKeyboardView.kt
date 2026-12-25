package dev.daz.pianotrainer.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.daz.pianotrainer.midi.MidiConstants

private val WhiteKeyDefault = Color(0xFFE6E8EC)
private val WhiteKeyBorder = Color(0xFF1A1D24)
private val BlackKeyDefault = Color(0xFF1B1E24)
private val ActiveKeyBase = Color(0xFF4F9CF9)
private val ActiveBlackKeyBase = Color(0xFF7CB7FF)

/**
 * Full 88-key piano visualizer (A0 = MIDI 21 to C8 = MIDI 108) with velocity-scaled highlights.
 */
@Composable
fun PianoKeyboardView(
    activeNotes: Map<Int, Int>,
    modifier: Modifier = Modifier,
) {
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(170.dp)
            .background(Color(0xFF0E1014)),
    ) {
        val whiteKeyCount = 52
        val whiteKeyWidth = size.width / whiteKeyCount
        val whiteKeyHeight = size.height
        val blackKeyWidth = whiteKeyWidth * 0.62f
        val blackKeyHeight = whiteKeyHeight * 0.61f

        val whiteKeyX = HashMap<Int, Float>(whiteKeyCount)
        var currentWhiteIndex = 0

        // Draw white keys first.
        for (note in MidiConstants.PIANO_MIN_NOTE..MidiConstants.PIANO_MAX_NOTE) {
            if (!MidiConstants.isBlackKey(note)) {
                val x = currentWhiteIndex * whiteKeyWidth
                whiteKeyX[note] = x
                val velocity = activeNotes[note]
                val fill = if (velocity != null) {
                    val strength = (0.35f + (velocity / 127f) * 0.65f).coerceIn(0.35f, 1f)
                    ActiveKeyBase.copy(alpha = strength)
                } else {
                    WhiteKeyDefault
                }

                drawRoundRect(
                    color = fill,
                    topLeft = Offset(x + 0.5f, 0f),
                    size = Size(whiteKeyWidth - 1f, whiteKeyHeight - 2f),
                    cornerRadius = CornerRadius(3f, 3f),
                )
                drawRoundRect(
                    color = WhiteKeyBorder,
                    topLeft = Offset(x + 0.5f, 0f),
                    size = Size(whiteKeyWidth - 1f, whiteKeyHeight - 2f),
                    cornerRadius = CornerRadius(3f, 3f),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1f),
                )

                // Subtle marker dot on Middle C (C4 = MIDI 60).
                if (note == 60) {
                    drawCircle(
                        color = if (velocity != null) Color.White else Color(0xFF4F9CF9),
                        radius = (whiteKeyWidth * 0.16f).coerceAtLeast(3f),
                        center = Offset(x + whiteKeyWidth / 2f, whiteKeyHeight - 14f),
                    )
                }

                currentWhiteIndex++
            }
        }

        // Draw black keys layered on top.
        for (note in MidiConstants.PIANO_MIN_NOTE..MidiConstants.PIANO_MAX_NOTE) {
            if (MidiConstants.isBlackKey(note)) {
                val leftWhiteX = whiteKeyX[note - 1] ?: continue
                val x = leftWhiteX + whiteKeyWidth - (blackKeyWidth / 2f)
                val velocity = activeNotes[note]
                val fill = if (velocity != null) {
                    val strength = (0.45f + (velocity / 127f) * 0.55f).coerceIn(0.45f, 1f)
                    ActiveBlackKeyBase.copy(alpha = strength)
                } else {
                    BlackKeyDefault
                }

                drawRoundRect(
                    color = fill,
                    topLeft = Offset(x, 0f),
                    size = Size(blackKeyWidth, blackKeyHeight),
                    cornerRadius = CornerRadius(2.5f, 2.5f),
                )
            }
        }
    }
}
