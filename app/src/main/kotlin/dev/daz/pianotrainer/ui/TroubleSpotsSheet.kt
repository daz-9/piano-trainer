package dev.daz.pianotrainer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.daz.pianotrainer.score.CoachReport
import dev.daz.pianotrainer.score.CrossPieceSummary
import dev.daz.pianotrainer.score.PracticePrescription
import dev.daz.pianotrainer.score.TroubleSpotsSummary

/**
 * Calm, honest, non-gamified view of practice deficiencies found during the current session.
 * Includes the offline Practice Coach diagnosis, chord/hand sync timing (ms), and cross-piece summary.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TroubleSpotsSheet(
    summary: TroubleSpotsSummary,
    crossPiece: CrossPieceSummary = CrossPieceSummary(),
    coachReport: CoachReport,
    onApplyPrescription: (PracticePrescription) -> Unit,
    onLoopRange: (IntRange) -> Unit,
    onClearStats: () -> Unit,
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Trouble Spots",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFFF0F2F5),
                    )
                    Text(
                        text = "Session: ${summary.totalStepsCompleted} steps played · ${summary.totalMisses} wrong hits",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF9AA3B2),
                    )
                }

                if (summary.totalStepsCompleted > 0 || summary.totalMisses > 0) {
                    TextButton(onClick = onClearStats) {
                        Text("Clear", color = Color(0xFF8CC0FF))
                    }
                }
            }

            if (summary.isEmpty && crossPiece.piecesTracked == 0) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFF12151B))
                        .padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "No recurring trouble spots yet — keep practicing and patterns will appear here.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color(0xFF8C96A6),
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (summary.chordSpreadSamples > 0 || summary.handSyncSamples > 0) {
                        item(key = "chord_sync_card") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color(0xFF1D222D))
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = "Chord & Hand Sync",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color(0xFF9BC6FF),
                                )
                                if (summary.chordSpreadSamples > 0) {
                                    Text(
                                        text = "Avg chord spread: ${summary.avgChordSpreadMs} ms (${summary.chordSpreadSamples} chords)",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontFamily = FontFamily.Monospace,
                                        color = Color(0xFFE0E5EE),
                                    )
                                }
                                if (summary.handSyncSamples > 0) {
                                    val d = summary.avgRhMinusLhMs
                                    val syncLabel = when {
                                        kotlin.math.abs(d) <= 12L -> "RH & LH land together (~${kotlin.math.abs(d)} ms)"
                                        d > 0L -> "RH lands ~${d} ms after LH"
                                        else -> "LH lands ~${-d} ms after RH"
                                    }
                                    Text(
                                        text = "$syncLabel (${summary.handSyncSamples} two-hand chords)",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color(0xFFB4C0D2),
                                    )
                                }
                            }
                        }
                    }

                    if (crossPiece.piecesTracked >= 1 && (crossPiece.totalMisses > 0 || crossPiece.chordSpreadSamples > 0)) {
                        item(key = "cross_piece_card") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color(0xFF1A2029))
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = "Across All Pieces (${crossPiece.piecesTracked})",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color(0xFF9BE7B7),
                                )
                                val handSplit = if (crossPiece.trebleMisses + crossPiece.bassMisses > 0) {
                                    val bassPct = (crossPiece.bassMisses * 100) / (crossPiece.trebleMisses + crossPiece.bassMisses)
                                    " · Bass $bassPct% / Treble ${100 - bassPct}% of misses"
                                } else {
                                    ""
                                }
                                Text(
                                    text = "${crossPiece.totalSteps} steps · ${crossPiece.totalMisses} misses$handSplit",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFFD6DAE2),
                                )
                                if (crossPiece.chordSpreadSamples > 0) {
                                    Text(
                                        text = "Overall chord spread: ${crossPiece.avgChordSpreadMs} ms",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = FontFamily.Monospace,
                                        color = Color(0xFF9AA3B2),
                                    )
                                }
                                if (crossPiece.topSubstitutions.isNotEmpty()) {
                                    val topSub = crossPiece.topSubstitutions.first()
                                    Text(
                                        text = "Most common mix-up: ${topSub.label} (${topSub.count}×)",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color(0xFFB4C0D2),
                                    )
                                }
                            }
                        }
                    }
                    val rx = coachReport.prescription
                    if (rx != null || coachReport.diagnoses.isNotEmpty()) {
                        item(key = "coach_card") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(Color(0xFF1A2535))
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(
                                    text = "Practice Coach",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color(0xFF9BC6FF),
                                )
                                for (dx in coachReport.diagnoses) {
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = dx.title,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            color = Color(0xFFF0F2F5),
                                        )
                                        Text(
                                            text = dx.detail,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = Color(0xFFB4C0D2),
                                        )
                                    }
                                }
                                if (rx != null) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(Color(0xFF22324A))
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "Suggested drill: ${rx.barLabel} · ${rx.handLabel} · ${rx.suggestedTempoPercent}%",
                                                style = MaterialTheme.typography.labelLarge,
                                                color = Color(0xFFEAF2FF),
                                            )
                                            Text(
                                                text = rx.reason,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Color(0xFF9FB2CE),
                                            )
                                        }
                                        Button(
                                            onClick = { onApplyPrescription(rx) },
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = Color(0xFF5BA4FC),
                                                contentColor = Color(0xFF07111C),
                                            ),
                                        ) {
                                            Text("Apply Drill")
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (summary.transitions.isNotEmpty()) {
                        item(key = "hdr_transitions") {
                            SectionLabel("Bars & Transitions")
                        }
                        items(summary.transitions, key = { "tr_${it.fromMeasure}_${it.toMeasure}" }) { tr ->
                            val details = buildList {
                                if (tr.missCount > 0) add(if (tr.missCount == 1) "1 miss" else "${tr.missCount} misses")
                                if (tr.avgHesitationMs > 0L) add("avg %.1fs".format(tr.avgHesitationMs / 1000.0))
                            }.joinToString(" · ")
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color(0xFF202530))
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = tr.label,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = Color(0xFFF0F2F5),
                                    )
                                    Text(
                                        text = details,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color(0xFFB4BDCB),
                                    )
                                }
                                Button(
                                    onClick = { onLoopRange(tr.loopRange) },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Color(0xFF2A3B54),
                                        contentColor = Color(0xFF9BC6FF),
                                    ),
                                ) {
                                    Text("Loop")
                                }
                            }
                        }
                    }

                    if (summary.noteSubstitutions.isNotEmpty()) {
                        item(key = "hdr_subs") {
                            HorizontalDivider(
                                color = Color(0xFF262B36),
                                modifier = Modifier.padding(vertical = 4.dp),
                            )
                            SectionLabel("Recurring Note Mistakes")
                        }
                        items(summary.noteSubstitutions, key = { "sub_${it.expectedPitch}_${it.pressedPitch}" }) { sub ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color(0xFF1C2029))
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = sub.label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontFamily = FontFamily.Monospace,
                                    color = Color(0xFFE6E8EC),
                                )
                                Text(
                                    text = "${sub.count}×",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = Color(0xFFE08C8C),
                                )
                            }
                        }
                    }

                    if (summary.chordIssues.isNotEmpty()) {
                        item(key = "hdr_chords") {
                            HorizontalDivider(
                                color = Color(0xFF262B36),
                                modifier = Modifier.padding(vertical = 4.dp),
                            )
                            SectionLabel("Chords & Simultaneous Notes")
                        }
                        items(summary.chordIssues, key = { "ch_${it.measureNumber}_${it.pitches}" }) { ch ->
                            val details = buildList {
                                if (ch.missCount > 0) add(if (ch.missCount == 1) "1 miss" else "${ch.missCount} misses")
                                if (ch.avgHesitationMs > 0L) add("avg %.1fs".format(ch.avgHesitationMs / 1000.0))
                            }.joinToString(" · ")
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color(0xFF1C2029))
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = ch.label,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontFamily = FontFamily.Monospace,
                                        color = Color(0xFFE6E8EC),
                                    )
                                    Text(
                                        text = details,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color(0xFF9AA3B2),
                                    )
                                }
                                TextButton(onClick = { onLoopRange(ch.measureNumber..ch.measureNumber) }) {
                                    Text("Loop", color = Color(0xFF8CC0FF))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = Color(0xFF8CC0FF),
        modifier = Modifier.padding(top = 4.dp),
    )
}
