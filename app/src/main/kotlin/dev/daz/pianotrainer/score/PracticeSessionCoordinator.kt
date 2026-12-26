package dev.daz.pianotrainer.score

import dev.daz.pianotrainer.midi.MidiEvent

data class MidiStepOutcome(
    val snapshot: PracticeSnapshot,
    val rhythmSummary: RhythmSummary? = null,
    val durationSummary: DurationSummary? = null,
    val insightsChanged: Boolean = false,
)

/**
 * Pure-Kotlin coordinator for live MIDI event processing during a practice session.
 * Keeps step verification, velocity cutoff, sustain-aware duration tracking, rhythm tracking,
 * and insight recording testable without Compose or Android dependencies.
 */
class PracticeSessionCoordinator(initialTimeMs: Long = 0L) {
    private var stepShownAtMs: Long = initialTimeMs
    private var lastCompletedMeasure: Int? = null
    private val chordNoteOnNanos = HashMap<Int, Long>()

    fun onMidiEvent(
        event: MidiEvent,
        nowMs: Long,
        nowNanos: Long,
        engine: PracticeEngine,
        minHitVelocity: Int,
        durationTrackingEnabled: Boolean,
        tempoModeActive: Boolean,
        tempoPercent: Int,
        expectedStepAtMs: Long,
        durationTracker: DurationTracker,
        rhythmTracker: RhythmTracker,
        insightsTracker: PracticeInsightsTracker,
    ): MidiStepOutcome {
        val isBelowCutoff = event is MidiEvent.NoteOn && event.velocity < minHitVelocity
        val before = engine.snapshot()
        val after = when {
            isBelowCutoff -> before
            event is MidiEvent.NoteOn -> engine.onNoteOn(event.note)
            event is MidiEvent.NoteOff -> engine.onNoteOff(event.note)
            else -> before
        }

        var updatedDuration: DurationSummary? = null
        var updatedRhythm: RhythmSummary? = null
        var insightsChanged = false

        if (event is MidiEvent.ControlChange && event.controller == 64 && durationTrackingEnabled) {
            if (durationTracker.onSustainPedal(event.value, nowMs)) {
                updatedDuration = durationTracker.summary()
            }
        }

        if (event is MidiEvent.NoteOff && durationTrackingEnabled) {
            if (durationTracker.onNoteOff(event.note, nowMs)) {
                updatedDuration = durationTracker.summary()
            }
        }

        if (event is MidiEvent.NoteOn && !isBelowCutoff) {
            if (event.note in before.expectedPitches) {
                val ts = event.timestampNanos.takeIf { it > 0L } ?: nowNanos
                chordNoteOnNanos.putIfAbsent(event.note, ts)
                if (durationTrackingEnabled) {
                    val expectedNote = engine.steps().getOrNull(before.stepIndex)
                        ?.notes?.firstOrNull { it.event.pitch == event.note }
                    if (expectedNote != null) {
                        val scale = (tempoPercent / 100.0).coerceAtLeast(0.25)
                        durationTracker.onNoteOn(event.note, nowMs, expectedNote.event.durationMs / scale)
                    }
                }
            }
            if (tempoModeActive && expectedStepAtMs > 0L && event.note in before.expectedPitches) {
                if (rhythmTracker.recordHit(nowMs, expectedStepAtMs)) {
                    updatedRhythm = rhythmTracker.summary()
                }
            }

            val advanced = after.stepIndex != before.stepIndex || (after.isComplete && !before.isComplete)
            if (advanced) {
                if (chordNoteOnNanos.size >= 2) {
                    insightsTracker.recordChordTiming(chordNoteOnNanos)
                }
                chordNoteOnNanos.clear()
                val elapsed = (nowMs - stepShownAtMs).coerceAtLeast(0L)
                insightsTracker.recordStepCompleted(
                    expectedPitches = before.expectedPitches,
                    fromMeasure = lastCompletedMeasure,
                    toMeasure = before.currentMeasure,
                    elapsedMs = elapsed,
                )
                lastCompletedMeasure = before.currentMeasure
                stepShownAtMs = nowMs
                insightsChanged = true
            } else if (event.note in after.wrongPitches && event.note !in before.wrongPitches) {
                insightsTracker.recordWrongNote(
                    expectedPitches = after.expectedPitches,
                    wrongPitch = event.note,
                    fromMeasure = lastCompletedMeasure,
                    toMeasure = after.currentMeasure,
                )
                insightsChanged = true
            }
        }

        return MidiStepOutcome(
            snapshot = after,
            rhythmSummary = updatedRhythm,
            durationSummary = updatedDuration,
            insightsChanged = insightsChanged,
        )
    }

    companion object {
        /**
         * Applies user fingering overrides (highest precedence) and visual-only auto-fingering
         * (lowest precedence, only when the score lacks an explicit fingering) without mutating
         * the underlying [PracticeEngine] steps.
         */
        fun applyFingeringOverlays(
            baseSteps: List<PracticeStep>,
            autoFingeringOverlay: Map<Triple<Int, Long, Int>, Int>,
            fingeringOverrides: Map<String, Int>,
        ): List<PracticeStep> {
            if (autoFingeringOverlay.isEmpty() && fingeringOverrides.isEmpty()) return baseSteps
            return baseSteps.map { step ->
                step.copy(
                    notes = step.notes.map { sn ->
                        val overrideKey = "${sn.event.trackIndex}:${sn.event.startTick}:${sn.event.pitch}"
                        val overrideF = fingeringOverrides[overrideKey]
                        if (overrideF != null) {
                            sn.copy(event = sn.event.copy(fingering = overrideF))
                        } else if (sn.event.fingering != null) {
                            sn
                        } else {
                            val autoF = autoFingeringOverlay[
                                Triple(sn.event.trackIndex, sn.event.startTick, sn.event.pitch),
                            ]
                            if (autoF != null) sn.copy(event = sn.event.copy(fingering = autoF)) else sn
                        }
                    },
                )
            }
        }
    }
}
