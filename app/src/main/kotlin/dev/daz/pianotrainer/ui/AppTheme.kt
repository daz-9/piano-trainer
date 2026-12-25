package dev.daz.pianotrainer.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    DARK("Dark"),
    LIGHT("Light"),
}

enum class ThemePalette(val label: String, val swatch: Color) {
    SLATE("Slate", Color(0xFF5BA4FC)),
    SAGE("Sage", Color(0xFF6EC49C)),
    AMBER("Amber", Color(0xFFE8B25D)),
    PLUM("Plum", Color(0xFFB69DF8)),
    DYNAMIC("Dynamic", Color(0xFF7CB7FF)),
}

@Composable
fun PianoTrainerTheme(
    themeMode: ThemeMode,
    themePalette: ThemePalette,
    content: @Composable () -> Unit,
) {
    val isDark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }

    val context = LocalContext.current
    val colorScheme = if (themePalette == ThemePalette.DYNAMIC && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        paletteColorScheme(themePalette, isDark)
    }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content,
    )
}

private fun paletteColorScheme(palette: ThemePalette, isDark: Boolean): ColorScheme {
    val effective = if (palette == ThemePalette.DYNAMIC) ThemePalette.SLATE else palette
    return if (isDark) {
        when (effective) {
            ThemePalette.SLATE -> darkColorScheme(
                primary = Color(0xFF5BA4FC),
                onPrimary = Color(0xFF07111C),
                primaryContainer = Color(0xFF223047),
                onPrimaryContainer = Color(0xFF9BC6FF),
                secondaryContainer = Color(0xFF283244),
                onSecondaryContainer = Color(0xFFEAF2FF),
                background = Color(0xFF0E1014),
                surface = Color(0xFF161A22),
                surfaceVariant = Color(0xFF202530),
                onBackground = Color(0xFFF3F5F8),
                onSurface = Color(0xFFF3F5F8),
                onSurfaceVariant = Color(0xFFB4BDCB),
                outlineVariant = Color(0xFF262C39),
                error = Color(0xFFE08C8C),
            )
            ThemePalette.SAGE -> darkColorScheme(
                primary = Color(0xFF6EC49C),
                onPrimary = Color(0xFF071A12),
                primaryContainer = Color(0xFF1E3A2E),
                onPrimaryContainer = Color(0xFFA7E8C9),
                secondaryContainer = Color(0xFF22332B),
                onSecondaryContainer = Color(0xFFDFF7EA),
                background = Color(0xFF0E1210),
                surface = Color(0xFF151C18),
                surfaceVariant = Color(0xFF1F2823),
                onBackground = Color(0xFFF1F6F3),
                onSurface = Color(0xFFF1F6F3),
                onSurfaceVariant = Color(0xFFAABAB1),
                outlineVariant = Color(0xFF26332C),
                error = Color(0xFFE08C8C),
            )
            ThemePalette.AMBER -> darkColorScheme(
                primary = Color(0xFFE8B25D),
                onPrimary = Color(0xFF1C1204),
                primaryContainer = Color(0xFF3E2F16),
                onPrimaryContainer = Color(0xFFFAD89D),
                secondaryContainer = Color(0xFF332919),
                onSecondaryContainer = Color(0xFFF8EBD3),
                background = Color(0xFF12100C),
                surface = Color(0xFF1C1812),
                surfaceVariant = Color(0xFF28221A),
                onBackground = Color(0xFFF6F2EB),
                onSurface = Color(0xFFF6F2EB),
                onSurfaceVariant = Color(0xFFBDB4A5),
                outlineVariant = Color(0xFF332B20),
                error = Color(0xFFE08C8C),
            )
            ThemePalette.PLUM -> darkColorScheme(
                primary = Color(0xFFB69DF8),
                onPrimary = Color(0xFF160B2E),
                primaryContainer = Color(0xFF31244E),
                onPrimaryContainer = Color(0xFFDCCEFF),
                secondaryContainer = Color(0xFF2A223C),
                onSecondaryContainer = Color(0xFFEEE6FF),
                background = Color(0xFF100E15),
                surface = Color(0xFF181522),
                surfaceVariant = Color(0xFF231F30),
                onBackground = Color(0xFFF4F1F9),
                onSurface = Color(0xFFF4F1F9),
                onSurfaceVariant = Color(0xFFB5ADC4),
                outlineVariant = Color(0xFF2D273B),
                error = Color(0xFFE08C8C),
            )
            ThemePalette.DYNAMIC -> error("unreachable")
        }
    } else {
        when (effective) {
            ThemePalette.SLATE -> lightColorScheme(
                primary = Color(0xFF2A6BC2),
                onPrimary = Color(0xFFFFFFFF),
                primaryContainer = Color(0xFFD8E7FB),
                onPrimaryContainer = Color(0xFF102A4C),
                secondaryContainer = Color(0xFFE4E9F2),
                onSecondaryContainer = Color(0xFF1E293B),
                background = Color(0xFFF4F6FA),
                surface = Color(0xFFFFFFFF),
                surfaceVariant = Color(0xFFE9EDF4),
                onBackground = Color(0xFF141820),
                onSurface = Color(0xFF141820),
                onSurfaceVariant = Color(0xFF4F5969),
                outlineVariant = Color(0xFFD4DAE4),
                error = Color(0xFFB3261E),
            )
            ThemePalette.SAGE -> lightColorScheme(
                primary = Color(0xFF2E7D5B),
                onPrimary = Color(0xFFFFFFFF),
                primaryContainer = Color(0xFFD2EFE0),
                onPrimaryContainer = Color(0xFF0C3020),
                secondaryContainer = Color(0xFFE0ECE6),
                onSecondaryContainer = Color(0xFF1B2E25),
                background = Color(0xFFF2F6F4),
                surface = Color(0xFFFFFFFF),
                surfaceVariant = Color(0xFFE5EDE8),
                onBackground = Color(0xFF121A16),
                onSurface = Color(0xFF121A16),
                onSurfaceVariant = Color(0xFF4C5E54),
                outlineVariant = Color(0xFFCEDAD3),
                error = Color(0xFFB3261E),
            )
            ThemePalette.AMBER -> lightColorScheme(
                primary = Color(0xFF9A6514),
                onPrimary = Color(0xFFFFFFFF),
                primaryContainer = Color(0xFFF8E4BE),
                onPrimaryContainer = Color(0xFF331E02),
                secondaryContainer = Color(0xFFEEE6D8),
                onSecondaryContainer = Color(0xFF2E2416),
                background = Color(0xFFF8F4EC),
                surface = Color(0xFFFFFDF9),
                surfaceVariant = Color(0xFFEDE6DA),
                onBackground = Color(0xFF1D1810),
                onSurface = Color(0xFF1D1810),
                onSurfaceVariant = Color(0xFF5F5647),
                outlineVariant = Color(0xFFDCD3C4),
                error = Color(0xFFB3261E),
            )
            ThemePalette.PLUM -> lightColorScheme(
                primary = Color(0xFF6750A4),
                onPrimary = Color(0xFFFFFFFF),
                primaryContainer = Color(0xFFE8DDFF),
                onPrimaryContainer = Color(0xFF220D56),
                secondaryContainer = Color(0xFFEAE5F3),
                onSecondaryContainer = Color(0xFF261E38),
                background = Color(0xFFF6F3FA),
                surface = Color(0xFFFFFFFF),
                surfaceVariant = Color(0xFFECE7F4),
                onBackground = Color(0xFF181421),
                onSurface = Color(0xFF181421),
                onSurfaceVariant = Color(0xFF585069),
                outlineVariant = Color(0xFFD8D1E4),
                error = Color(0xFFB3261E),
            )
            ThemePalette.DYNAMIC -> error("unreachable")
        }
    }
}
