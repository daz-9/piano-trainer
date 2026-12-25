package dev.daz.pianotrainer

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import dev.daz.pianotrainer.midi.MidiConnectionManager
import dev.daz.pianotrainer.score.Score
import dev.daz.pianotrainer.score.ScorePrefsRepository
import dev.daz.pianotrainer.score.ScoreRepository
import dev.daz.pianotrainer.score.StoredScoreEntry
import dev.daz.pianotrainer.ui.MidiConnectionSheet
import dev.daz.pianotrainer.ui.PracticeScreen
import dev.daz.pianotrainer.ui.ScoreLibraryScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private lateinit var midiManager: MidiConnectionManager
    private lateinit var scoreRepository: ScoreRepository
    private lateinit var prefsRepository: ScorePrefsRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enableEdgeToEdge()

        midiManager = MidiConnectionManager(this)
        midiManager.startMonitoringUsb()
        scoreRepository = ScoreRepository(this)
        prefsRepository = ScorePrefsRepository(this)

        setContent {
            val scope = rememberCoroutineScope()
            var scores by remember { mutableStateOf(scoreRepository.listScores()) }
            var activeScore by remember { mutableStateOf<Pair<String, Score>?>(null) }
            var importStatus by remember { mutableStateOf<String?>(null) }
            var showMidiSheet by remember { mutableStateOf(false) }

            val colors = darkColorScheme(
                primary = Color(0xFF5BA4FC),
                background = Color(0xFF0E1014),
                surface = Color(0xFF161A22),
                onBackground = Color(0xFFF3F5F8),
                onSurface = Color(0xFFF3F5F8),
            )

            MaterialTheme(colorScheme = colors) {
                val current = activeScore
                if (current == null) {
                    ScoreLibraryScreen(
                        midiManager = midiManager,
                        scores = scores,
                        importStatus = importStatus,
                        onImportUri = { uri ->
                            scope.launch {
                                val result = withContext(Dispatchers.IO) {
                                    scoreRepository.importFromUri(uri)
                                }
                                result.onSuccess { entry ->
                                    scores = withContext(Dispatchers.IO) { scoreRepository.listScores() }
                                    importStatus = "Imported \"${entry.title}\""
                                }.onFailure { err ->
                                    importStatus = "Import failed: ${err.message ?: "invalid score file"}"
                                }
                            }
                        },
                        onOpenScore = { entry: StoredScoreEntry ->
                            scope.launch {
                                val loaded = withContext(Dispatchers.IO) {
                                    runCatching { scoreRepository.loadScore(entry.id) }
                                }
                                loaded.onSuccess { score ->
                                    activeScore = entry.id to score
                                }.onFailure { err ->
                                    importStatus = "Could not open score: ${err.message}"
                                }
                            }
                        },
                        onDeleteScore = { entry ->
                            scope.launch {
                                withContext(Dispatchers.IO) { scoreRepository.deleteScore(entry.id) }
                                scores = withContext(Dispatchers.IO) { scoreRepository.listScores() }
                                importStatus = "Removed \"${entry.title}\""
                            }
                        },
                        onOpenMidiSheet = { showMidiSheet = true },
                    )
                } else {
                    val (scoreId, scoreObj) = current
                    val initialPrefs = remember(scoreId) { prefsRepository.load(scoreId) }
                    PracticeScreen(
                        scoreId = scoreId,
                        score = scoreObj,
                        initialPrefs = initialPrefs,
                        onSavePrefs = { prefsRepository.save(scoreId, it) },
                        midiManager = midiManager,
                        onBackToLibrary = { activeScore = null },
                        onOpenMidiSheet = { showMidiSheet = true },
                    )
                }

                if (showMidiSheet) {
                    MidiConnectionSheet(
                        midiManager = midiManager,
                        onDismiss = { showMidiSheet = false },
                    )
                }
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
