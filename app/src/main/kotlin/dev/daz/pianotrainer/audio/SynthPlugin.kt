package dev.daz.pianotrainer.audio

/**
 * Compile-time contract for drop-in piano synthesis engines (e.g. additive, pfsynth, mda Piano, SF2).
 * Implementations should avoid Android dependencies where possible so they stay JVM unit-testable.
 */
interface PianoSynthEngine {
    val id: String
    val displayName: String
    val sampleRate: Int

    fun noteOn(pitch: Int, velocity: Int = 88)
    fun noteOff(pitch: Int)
    fun setSustainPedal(down: Boolean) {}
    fun allNotesOff()
    fun clear()

    /**
     * Renders [left.size] stereo float frames into [left] and [right] (nominal range -1.0..1.0).
     * Returns true if any voice was audible during this block.
     */
    fun renderStereo(left: FloatArray, right: FloatArray): Boolean
}

/**
 * Compile-time contract for drop-in stereo post-processing effects (e.g. Freeverb, FDN reverb).
 */
interface StereoAudioEffect {
    val id: String
    val displayName: String

    fun process(left: FloatArray, right: FloatArray, frames: Int)
    fun reset()
}

/**
 * No-op stereo effect used when reverb / FX processing is bypassed.
 */
class BypassEffect : StereoAudioEffect {
    override val id: String = "bypass"
    override val displayName: String = "Dry"

    override fun process(left: FloatArray, right: FloatArray, frames: Int) = Unit
    override fun reset() = Unit
}

data class SynthEngineEntry(
    val id: String,
    val displayName: String,
    val create: (sampleRate: Int) -> PianoSynthEngine,
)

data class AudioEffectEntry(
    val id: String,
    val displayName: String,
    val create: (sampleRate: Int) -> StereoAudioEffect,
)

/**
 * Registry of built-in synthesis engines and stereo effects.
 * Drop a new [PianoSynthEngine] or [StereoAudioEffect] implementation into this package
 * and register a factory entry here to expose it without changing the AudioTrack host.
 */
object SynthRegistry {
    val engines: List<SynthEngineEntry> = listOf(
        SynthEngineEntry(
            id = "additive_grand",
            displayName = "Grand",
            create = { sr -> PianoSynthCore(sampleRate = sr, voice = PianoVoice.GRAND) },
        ),
        SynthEngineEntry(
            id = "additive_felt",
            displayName = "Felt",
            create = { sr -> PianoSynthCore(sampleRate = sr, voice = PianoVoice.FELT) },
        ),
        SynthEngineEntry(
            id = "organ_pipe",
            displayName = "Pipe Organ",
            create = { sr -> OrganEngine(sampleRate = sr, mode = OrganEngine.Mode.PIPE) },
        ),
        SynthEngineEntry(
            id = "organ_tonewheel",
            displayName = "Tonewheel B3",
            create = { sr -> OrganEngine(sampleRate = sr, mode = OrganEngine.Mode.TONEWHEEL) },
        ),
    )

    val effects: List<AudioEffectEntry> = listOf(
        AudioEffectEntry(
            id = "freeverb_room",
            displayName = "Room",
            create = { sr -> FreeverbEffect(sampleRate = sr) },
        ),
        AudioEffectEntry(
            id = "bypass",
            displayName = "Dry",
            create = { BypassEffect() },
        ),
    )

    fun createEngine(id: String, sampleRate: Int = 44100): PianoSynthEngine =
        (engines.firstOrNull { it.id == id } ?: engines.first()).create(sampleRate)

    fun createEffect(id: String, sampleRate: Int = 44100): StereoAudioEffect =
        (effects.firstOrNull { it.id == id } ?: effects.first()).create(sampleRate)
}
