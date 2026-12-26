package dev.daz.pianotrainer.score

/**
 * Pure-Kotlin live free-play interval and chord detector.
 * Works directly on a set of currently held MIDI pitch numbers (0..127).
 */
object ChordDetector {
    private val NOTE_NAMES = arrayOf("C", "C#", "D", "Eb", "E", "F", "F#", "G", "Ab", "A", "Bb", "B")

    private val INTERVAL_NAMES = mapOf(
        0 to "Unison",
        1 to "Minor 2nd",
        2 to "Major 2nd",
        3 to "Minor 3rd",
        4 to "Major 3rd",
        5 to "Perfect 4th",
        6 to "Tritone",
        7 to "Perfect 5th",
        8 to "Minor 6th",
        9 to "Major 6th",
        10 to "Minor 7th",
        11 to "Major 7th",
        12 to "Octave",
    )

    // Ordered from most specific (4-note) to triads / dyads.
    private val CHORD_TEMPLATES: List<Pair<Set<Int>, String>> = listOf(
        setOf(0, 4, 7, 11) to "maj7",
        setOf(0, 4, 7, 10) to "7",
        setOf(0, 3, 7, 10) to "m7",
        setOf(0, 3, 7, 11) to "m(maj7)",
        setOf(0, 3, 6, 9) to "dim7",
        setOf(0, 3, 6, 10) to "m7b5",
        setOf(0, 4, 7, 9) to "6",
        setOf(0, 3, 7, 9) to "m6",
        setOf(0, 2, 4, 7) to "add9",
        setOf(0, 2, 3, 7) to "m(add9)",
        setOf(0, 4, 8, 10) to "aug7",
        setOf(0, 4, 7) to "",
        setOf(0, 3, 7) to "m",
        setOf(0, 3, 6) to "dim",
        setOf(0, 4, 8) to "aug",
        setOf(0, 2, 7) to "sus2",
        setOf(0, 5, 7) to "sus4",
        setOf(0, 7) to "5",
    )

    /**
     * Returns a compact label describing the held MIDI pitches, e.g.
     * "C", "Major 3rd", "Cmaj7", or "C/E" (inversion), or null if empty.
     */
    fun detect(pitches: Collection<Int>): String? {
        if (pitches.isEmpty()) return null
        val sorted = pitches.map { it.coerceIn(0, 127) }.distinct().sorted()
        val bassPc = sorted.first() % 12
        val pcs = sorted.map { it % 12 }.distinct()

        if (pcs.size == 1) {
            return if (sorted.size == 1) NOTE_NAMES[bassPc] else "${NOTE_NAMES[bassPc]} (Octave)"
        }

        if (sorted.size == 2) {
            val semitones = sorted[1] - sorted[0]
            val interval = when {
                semitones <= 12 -> INTERVAL_NAMES[semitones]
                semitones % 12 == 0 -> "${semitones / 12} Octaves"
                else -> INTERVAL_NAMES[semitones % 12]?.let { "Compound $it" }
            }
            return interval ?: "${NOTE_NAMES[bassPc]}–${NOTE_NAMES[sorted[1] % 12]}"
        }

        val pcSet = pcs.toSet()
        // Try bass as root across all templates first so root-position chords win ties
        // (e.g. C6 vs Am7/C, Dsus4 vs Gsus2/D).
        val orderedRoots = listOf(bassPc) + pcs.filter { it != bassPc }
        for (root in orderedRoots) {
            val transposed = pcSet.map { (it - root + 12) % 12 }.toSet()
            for ((template, suffix) in CHORD_TEMPLATES) {
                if (template.size == pcSet.size && transposed == template) {
                    val base = "${NOTE_NAMES[root]}$suffix"
                    return if (root == bassPc) base else "$base/${NOTE_NAMES[bassPc]}"
                }
            }
        }

        return pcs.joinToString("-") { NOTE_NAMES[it] }
    }
}
