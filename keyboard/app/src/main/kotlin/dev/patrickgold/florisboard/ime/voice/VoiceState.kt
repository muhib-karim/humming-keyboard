package dev.patrickgold.florisboard.ime.voice

/** What the voice panel shows. Immutable snapshot, published through [HummingVoice.state]. */
data class VoiceState(
    val open: Boolean = false,
    val phase: Phase = Phase.IDLE,
    val transcript: String = "",
    val message: String = "",
    val level: Float = 0f,
    val levels: List<Float> = emptyList(),
    val startedAt: Long = 0L,
    val clean: Boolean = true,
    val downloadPct: Int = -1,
    /** The speech model is on the phone: dictation needs no network at all (the panel shows an Offline badge). */
    val offline: Boolean = false,
    /** Bluetooth headset in use for this dictation, or null. */
    val headset: String? = null,
    /** Nothing from this dictation is kept (keyboard incognito or voice incognito). */
    val incognito: Boolean = false,
    val routeLabel: String = "",
    val recoveryCanInsert: Boolean = false,
    val undoAvailable: Boolean = false,
    val levelTick: Long = 0L,
) {
    enum class Phase { IDLE, PREPARING, LISTENING, FINISHING, RECOVERABLE, NO_SPEECH, ERROR }
}
