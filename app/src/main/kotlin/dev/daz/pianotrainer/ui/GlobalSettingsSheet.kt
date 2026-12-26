package dev.daz.pianotrainer.ui

import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Crisp vector gear icon button (zero extra icon-pack dependencies) for opening Global Settings.
 */
@Composable
fun SettingsGearButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.onSurface,
) {
    Box(
        modifier = modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
            .semantics {
                contentDescription = "Global settings"
                role = Role.Button
            }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(20.dp)) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val outerR = size.minDimension * 0.44f
            val innerR = size.minDimension * 0.28f
            val holeR = size.minDimension * 0.14f
            val stroke = size.minDimension * 0.12f

            // 8 gear teeth
            for (i in 0 until 8) {
                val angle = i * (PI / 4.0)
                val sx = cx + (innerR * cos(angle)).toFloat()
                val sy = cy + (innerR * sin(angle)).toFloat()
                val ex = cx + (outerR * cos(angle)).toFloat()
                val ey = cy + (outerR * sin(angle)).toFloat()
                drawLine(tint, Offset(sx, sy), Offset(ex, ey), strokeWidth = stroke * 1.15f, cap = StrokeCap.Round)
            }
            // Gear body ring + center hole
            drawCircle(tint, radius = innerR, center = Offset(cx, cy), style = Stroke(width = stroke * 1.2f))
            drawCircle(tint, radius = holeR, center = Offset(cx, cy), style = Stroke(width = stroke * 0.7f))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun GlobalSettingsSheet(
    minHitVelocity: Int,
    durationTrackingEnabled: Boolean,
    themeMode: ThemeMode,
    themePalette: ThemePalette,
    darkSheetMusic: Boolean,
    onMinHitVelocityChange: (Int) -> Unit,
    onDurationTrackingChange: (Boolean) -> Unit,
    onThemeModeChange: (ThemeMode) -> Unit,
    onThemePaletteChange: (ThemePalette) -> Unit,
    onDarkSheetMusicChange: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 8.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Text(
                text = "Settings",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )

            // Piano Input Sensitivity / Velocity Cutoff
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Minimum Hit Velocity (Cutoff)",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = if (minHitVelocity <= 1) "1 (Off)" else "$minHitVelocity / 127",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }

                val velocitySliderState = remember {
                    SliderState(
                        value = minHitVelocity.toFloat(),
                        trackRange = 1f..64f,
                    )
                }
                LaunchedEffect(minHitVelocity) {
                    val target = minHitVelocity.toFloat()
                    if (velocitySliderState.value != target) {
                        velocitySliderState.value = target
                    }
                }
                Slider(
                    state = velocitySliderState,
                    onValueChange = {
                        velocitySliderState.value = it
                        onMinHitVelocityChange(it.toInt().coerceIn(1, 64))
                    },
                )
                Text(
                    text = if (minHitVelocity <= 1) {
                        "Accepts every MIDI note hit (velocity 1–127). Raise this to ignore accidental light key brushes."
                    } else {
                        "Hits softer than velocity $minHitVelocity are ignored on the sheet music (still shown on the keyboard)."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // Note-Duration Tracking Toggle
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Note Duration Tracking",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FilterChip(
                        selected = durationTrackingEnabled,
                        onClick = { onDurationTrackingChange(true) },
                        shape = RoundedCornerShape(16.dp),
                        label = { Text("On") },
                    )
                    FilterChip(
                        selected = !durationTrackingEnabled,
                        onClick = { onDurationTrackingChange(false) },
                        shape = RoundedCornerShape(16.dp),
                        label = { Text("Off") },
                    )
                }
                Text(
                    text = "Measures how long you hold each note compared to its written value (respecting sustain pedal CC 64).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Appearance: Mode
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Appearance",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ThemeMode.entries.forEach { mode ->
                        FilterChip(
                            selected = themeMode == mode,
                            onClick = { onThemeModeChange(mode) },
                            shape = RoundedCornerShape(16.dp),
                            label = { Text(mode.label) },
                        )
                    }
                }
            }

            // Material 3 Theme Palette
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Material 3 Theme",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                val availablePalettes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    ThemePalette.entries
                } else {
                    ThemePalette.entries.filter { it != ThemePalette.DYNAMIC }
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    availablePalettes.forEach { palette ->
                        val selected = themePalette == palette
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(18.dp))
                                .background(
                                    if (selected) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant
                                    },
                                )
                                .border(
                                    width = if (selected) 2.dp else 1.dp,
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.outlineVariant
                                    },
                                    shape = RoundedCornerShape(18.dp),
                                )
                                .clickable { onThemePaletteChange(palette) }
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(16.dp)
                                    .clip(CircleShape)
                                    .background(palette.swatch),
                            )
                            Text(
                                text = palette.label,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                            )
                        }
                    }
                }
            }

            // Sheet Music Paper
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Sheet Music Paper",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FilterChip(
                        selected = !darkSheetMusic,
                        onClick = { onDarkSheetMusicChange(false) },
                        shape = RoundedCornerShape(16.dp),
                        label = { Text("White Paper") },
                    )
                    FilterChip(
                        selected = darkSheetMusic,
                        onClick = { onDarkSheetMusicChange(true) },
                        shape = RoundedCornerShape(16.dp),
                        label = { Text("Dark Paper") },
                    )
                }
            }
        }
    }
}
