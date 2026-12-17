package dev.patrickgold.florisboard.ime.voice

/** Presentation only: no microphone, permissions, routing or transcription logic. */
internal enum class VoiceFeedback(val label: String, val primaryAction: String, val canAct: Boolean = true) {
    READY("Ready to dictate", "Start dictating"),
    PREPARING("Getting ready", "Preparing dictation", false),
    DOWNLOAD("Getting voice model", "Downloading voice model", false),
    LISTENING("Listening", "Stop dictating"),
    PROCESSING("Processing", "Processing dictation", false),
    ERROR("Could not dictate", "Retry dictation"),
    ;

    companion object {
        fun from(phase: VoiceState.Phase, downloadPct: Int) = when (phase) {
            VoiceState.Phase.LISTENING -> LISTENING
            VoiceState.Phase.FINISHING -> PROCESSING
            VoiceState.Phase.ERROR -> ERROR
            VoiceState.Phase.PREPARING -> if (downloadPct >= 0) DOWNLOAD else PREPARING
            VoiceState.Phase.IDLE -> if (downloadPct >= 0) DOWNLOAD else READY
        }
    }
}

/** Trailing, oldest-to-newest display of real meter values; a missing or invalid value stays silent. */
internal object VoiceWaveform {
    const val BAR_COUNT = 21

    fun barLevel(samples: List<Float>, bar: Int, barCount: Int = BAR_COUNT): Float {
        val level = samples.getOrNull(samples.size - barCount + bar) ?: return 0f
        return if (level.isFinite()) level.coerceIn(0f, 1f) else 0f
    }
}
