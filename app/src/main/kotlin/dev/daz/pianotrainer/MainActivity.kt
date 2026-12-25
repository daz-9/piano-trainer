package dev.daz.pianotrainer

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import dev.daz.pianotrainer.midi.MidiConnectionManager
import dev.daz.pianotrainer.ui.MidiMonitorScreen

class MainActivity : ComponentActivity() {
    private lateinit var midiManager: MidiConnectionManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enableEdgeToEdge()

        midiManager = MidiConnectionManager(this)
        midiManager.startMonitoringUsb()

        setContent {
            val colors = darkColorScheme(
                primary = Color(0xFF4F9CF9),
                background = Color(0xFF0E1014),
                surface = Color(0xFF161920),
                onBackground = Color(0xFFF0F2F5),
                onSurface = Color(0xFFF0F2F5),
            )
            MaterialTheme(colorScheme = colors) {
                MidiMonitorScreen(midiManager = midiManager)
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::midiManager.isInitialized) {
            midiManager.release()
        }
    }
}
