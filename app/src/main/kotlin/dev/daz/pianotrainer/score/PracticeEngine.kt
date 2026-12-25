package dev.daz.pianotrainer.score

/**
 * Pure-Kotlin wait-for-note practice state machine.
 * Honest, non-gamified feedback: tracks expected, correctly held, and wrong pressed notes.
 */
enum class PracticeHandFilter {
    BOTH,
    RIGHT,
    LEFT,
}

data class PracticeSnapshot(
    val stepIndex: Int,
    val totalSteps: Int,
    val currentMeasure: Int,
    val expectedPitches: Set<Int>,
    val matchedPitches: Set<Int>,
    val wrongPitches: Set<Int>,
    val isComplete: Boolean,
    val loopStartMeasure: Int?,
    val loopEndMeasure: Int?,
)

class PracticeEngine(
    private val prepared: PreparedScore,
    handFilter: PracticeHandFilter = PracticeHandFilter.BOTH,
) {
    var handFilter: PracticeHandFilter = handFilter
        private set

    var loopStartMeasure: Int? = null
        private set
    var loopEndMeasure: Int? = null
        private set

    private var activeSteps: List<PracticeStep> = filterSteps()
    private var currentStepIndex: Int = 0
    private val pressedPitches = LinkedHashSet<Int>()
    // Pitches held over from the step we just completed — never flagged as "wrong" until released.
    private val carryoverPitches = LinkedHashSet<Int>()
    private var isComplete: Boolean = activeSteps.isEmpty()

    private fun filterSteps(): List<PracticeStep> {
        val handFiltered = prepared.steps.mapNotNull { step ->
            val notes = when (handFilter) {
                PracticeHandFilter.BOTH -> step.notes
                PracticeHandFilter.RIGHT -> step.notes.filter { it.hand == HandAssignment.RIGHT }
                PracticeHandFilter.LEFT -> step.notes.filter { it.hand == HandAssignment.LEFT }
            }
            if (notes.isEmpty()) null else step.copy(notes = notes)
        }
        val startM = loopStartMeasure
        val endM = loopEndMeasure
        return if (startM != null && endM != null && startM <= endM) {
            handFiltered.filter { it.measureNumber in startM..endM }
        } else {
            handFiltered
        }
    }

    fun steps(): List<PracticeStep> = activeSteps

    /**
     * Returns all steps matching the current hand filter (ignoring any A–B measure loop),
     * so the stationary sheet-music page never collapses when looping a single bar.
     */
    fun allHandSteps(): List<PracticeStep> = prepared.steps.mapNotNull { step ->
        val notes = when (handFilter) {
            PracticeHandFilter.BOTH -> step.notes
            PracticeHandFilter.RIGHT -> step.notes.filter { it.hand == HandAssignment.RIGHT }
            PracticeHandFilter.LEFT -> step.notes.filter { it.hand == HandAssignment.LEFT }
        }
        if (notes.isEmpty()) null else step.copy(notes = notes)
    }

    fun setHandFilter(filter: PracticeHandFilter) {
        if (handFilter == filter) return
        handFilter = filter
        activeSteps = filterSteps()
        currentStepIndex = 0
        isComplete = activeSteps.isEmpty()
    }

    fun setMeasureLoop(startMeasure: Int?, endMeasure: Int?) {
        loopStartMeasure = startMeasure
        loopEndMeasure = endMeasure
        activeSteps = filterSteps()
        currentStepIndex = 0
        isComplete = activeSteps.isEmpty()
    }

    fun reset() {
        currentStepIndex = 0
        isComplete = activeSteps.isEmpty()
        pressedPitches.clear()
        carryoverPitches.clear()
    }

    fun jumpToStep(index: Int) {
        carryoverPitches.clear()
        if (activeSteps.isEmpty()) {
            currentStepIndex = 0
            isComplete = true
            return
        }
        currentStepIndex = index.coerceIn(0, activeSteps.lastIndex)
        isComplete = false
    }

    fun previousMeasure() {
        if (activeSteps.isEmpty()) return
        val curMeasure = activeSteps.getOrNull(currentStepIndex)?.measureNumber ?: return
        val targetIdx = activeSteps.indexOfLast { it.measureNumber < curMeasure }
        val prevMeasureNum = if (targetIdx >= 0) activeSteps[targetIdx].measureNumber else activeSteps.first().measureNumber
        val firstOfMeasure = activeSteps.indexOfFirst { it.measureNumber == prevMeasureNum }
        jumpToStep(firstOfMeasure.coerceAtLeast(0))
    }

    fun nextMeasure() {
        if (activeSteps.isEmpty()) return
        val curMeasure = activeSteps.getOrNull(currentStepIndex)?.measureNumber ?: return
        val nextIdx = activeSteps.indexOfFirst { it.measureNumber > curMeasure }
        if (nextIdx >= 0) jumpToStep(nextIdx)
    }

    fun onNoteOn(pitch: Int): PracticeSnapshot {
        // Re-pressing a key clears any carryover exemption from the previous step.
        carryoverPitches.remove(pitch)
        pressedPitches.add(pitch)
        if (!isComplete && activeSteps.isNotEmpty()) {
            val expected = activeSteps[currentStepIndex].pitches
            // Require the newly pressed pitch itself to be expected so a wrong key
            // can never accidentally advance a step whose expected note is still held.
            if (pitch in expected && pressedPitches.containsAll(expected)) {
                // Keep currently held matched notes exempt from "wrong" feedback on the next step.
                carryoverPitches.clear()
                carryoverPitches.addAll(pressedPitches)
                advanceStep()
            }
        }
        return snapshot()
    }

    fun onNoteOff(pitch: Int): PracticeSnapshot {
        pressedPitches.remove(pitch)
        carryoverPitches.remove(pitch)
        return snapshot()
    }

    private fun advanceStep() {
        if (currentStepIndex < activeSteps.lastIndex) {
            currentStepIndex++
        } else if (loopStartMeasure != null && loopEndMeasure != null) {
            // Seamlessly wrap inside A-B loop.
            currentStepIndex = 0
        } else {
            isComplete = true
        }
    }

    fun snapshot(): PracticeSnapshot {
        val currentStep = activeSteps.getOrNull(currentStepIndex)
        val expected = if (isComplete) emptySet() else (currentStep?.pitches ?: emptySet())
        val matched = pressedPitches.intersect(expected)
        val wrong = if (isComplete) {
            emptySet()
        } else {
            pressedPitches.subtract(expected).subtract(carryoverPitches)
        }
        return PracticeSnapshot(
            stepIndex = currentStepIndex,
            totalSteps = activeSteps.size,
            currentMeasure = currentStep?.measureNumber ?: 1,
            expectedPitches = expected,
            matchedPitches = matched,
            wrongPitches = wrong,
            isComplete = isComplete,
            loopStartMeasure = loopStartMeasure,
            loopEndMeasure = loopEndMeasure,
        )
    }
}
