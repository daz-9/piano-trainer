package dev.daz.pianotrainer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.daz.pianotrainer.midi.MidiConstants
import dev.daz.pianotrainer.score.HandAssignment
import dev.daz.pianotrainer.score.Score

/**
 * Lets the user assign each track in a multi-track MuseScore .mid / MusicXML file
 * to Right Hand, Left Hand, Both (split at splitPoint), or Mute.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackAssignmentSheet(
    score: Score,
    assignments: Map<Int, HandAssignment>,
    splitPoint: Int,
    onAssign: (trackIndex: Int, hand: HandAssignment) -> Unit,
    onSplitPointChange: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color(0xFF161920),
        contentColor = Color(0xFFF0F2F5),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column {
                Text(
                    text = "Track & Hand Assignment",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFFF0F2F5),
                )
                Text(
                    text = "Map each score track to Right, Left, Both (split), or Mute.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF9AA3B2),
                )
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 260.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(score.parts, key = { it.trackIndex }) { part ->
                    val current = assignments[part.trackIndex] ?: part.defaultHand
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0xFF202530))
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = part.name,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                                color = Color(0xFFF0F2F5),
                            )
                            Text(
                                text = "${part.noteCount} notes" + if (part.isPercussion) " · Drums" else "",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFF9AA3B2),
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (hand in HandAssignment.entries) {
                                val label = when (hand) {
                                    HandAssignment.RIGHT -> "Right"
                                    HandAssignment.LEFT -> "Left"
                                    HandAssignment.BOTH -> "Both"
                                    HandAssignment.MUTE -> "Mute"
                                }
                                FilterChip(
                                    selected = current == hand,
                                    onClick = { onAssign(part.trackIndex, hand) },
                                    label = { Text(label) },
                                )
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = Color(0xFF262B36))

            // Split point control for SMF Type 0 / "Both" tracks
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Hand Split Point (for \"Both\" tracks)",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color(0xFFD6DAE2),
                    )
                    Text(
                        text = MidiConstants.noteName(splitPoint),
                        style = MaterialTheme.typography.labelLarge,
                        color = Color(0xFF7CB7FF),
                    )
                }
                val splitSliderState = remember {
                    SliderState(
                        value = splitPoint.toFloat(),
                        steps = 23,
                        trackRange = 48f..72f, // C3..C5
                    )
                }
                LaunchedEffect(splitPoint) {
                    val target = splitPoint.toFloat()
                    if (splitSliderState.value != target) {
                        splitSliderState.value = target
                    }
                }
                Slider(
                    state = splitSliderState,
                    onValueChange = {
                        splitSliderState.value = it
                        onSplitPointChange(it.toInt())
                    },
                )
            }
        }
    }
}
