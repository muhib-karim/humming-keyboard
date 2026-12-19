package dev.patrickgold.florisboard.ime.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceFeedbackTest {
    @Test
    fun actualCaptureTakesPrecedenceOverModelProgress() {
        assertEquals(VoiceFeedback.LISTENING, VoiceFeedback.from(VoiceState.Phase.LISTENING, 50))
        assertEquals(VoiceFeedback.PROCESSING, VoiceFeedback.from(VoiceState.Phase.FINISHING, 50))
        assertEquals(VoiceFeedback.ERROR, VoiceFeedback.from(VoiceState.Phase.ERROR, 50))
    }

    @Test
    fun idlePreparingAndDownloadRemainDistinct() {
        assertEquals(VoiceFeedback.READY, VoiceFeedback.from(VoiceState.Phase.IDLE, -1))
        assertEquals(VoiceFeedback.PREPARING, VoiceFeedback.from(VoiceState.Phase.PREPARING, -1))
        assertEquals(VoiceFeedback.DOWNLOAD, VoiceFeedback.from(VoiceState.Phase.PREPARING, 0))
    }

    @Test
    fun buttonsDoNotOfferActionsForInProgressStates() {
        assertTrue(VoiceFeedback.READY.canAct)
        assertTrue(VoiceFeedback.LISTENING.canAct)
        assertTrue(VoiceFeedback.ERROR.canAct)
        assertFalse(VoiceFeedback.PREPARING.canAct)
        assertFalse(VoiceFeedback.DOWNLOAD.canAct)
        assertFalse(VoiceFeedback.PROCESSING.canAct)
    }

    @Test
    fun waveformPlacesTheNewestSampleOnTheRightAndLeavesMissingHistorySilent() {
        val samples = listOf(0.3f, 0.8f)
        val latest = VoiceWaveform.BAR_COUNT - 1
        assertEquals(0f, VoiceWaveform.barLevel(samples, 0), 0f)
        assertEquals(0.3f, VoiceWaveform.barLevel(samples, latest - 1), 0f)
        assertEquals(0.8f, VoiceWaveform.barLevel(samples, latest), 0f)
        assertEquals(0.8f, VoiceWaveform.barLevel(samples, bar = 3, barCount = 4), 0f)
    }

    @Test
    fun waveformClampsBoundsAndDoesNotManufactureActivity() {
        val latest = VoiceWaveform.BAR_COUNT - 1
        assertEquals(0f, VoiceWaveform.barLevel(emptyList(), latest), 0f)
        assertEquals(0f, VoiceWaveform.barLevel(listOf(Float.NaN), latest), 0f)
        assertEquals(0f, VoiceWaveform.barLevel(listOf(Float.POSITIVE_INFINITY), latest), 0f)
        assertEquals(0f, VoiceWaveform.barLevel(listOf(-5f), latest), 0f)
        assertEquals(1f, VoiceWaveform.barLevel(listOf(4f), latest), 0f)
    }

    @Test
    fun voiceKeepsOrdinaryKeysVisibleButSuspendsEditingOnlyDuringCapture() {
        val active = setOf(VoiceState.Phase.PREPARING, VoiceState.Phase.LISTENING, VoiceState.Phase.FINISHING)
        for (phase in VoiceState.Phase.entries) {
            assertEquals(phase in active, voiceStripBlocksKeys(phase))
        }
        assertEquals(VoiceFeedback.RECOVERY, VoiceFeedback.from(VoiceState.Phase.RECOVERABLE, -1))
        assertEquals(VoiceFeedback.NO_SPEECH, VoiceFeedback.from(VoiceState.Phase.NO_SPEECH, -1))
    }

    @Test
    fun radialLevelMapsNewestSampleFirstAndSanitizesInvalidValues() {
        val samples = listOf(0.2f, 0.7f)
        assertEquals(0.7f, VoiceWaveform.radialLevel(samples, 0), 0f)
        assertEquals(0.2f, VoiceWaveform.radialLevel(samples, 1), 0f)
        assertEquals(0f, VoiceWaveform.radialLevel(samples, 2), 0f)
        assertEquals(0f, VoiceWaveform.radialLevel(samples, -1), 0f)
        assertEquals(0f, VoiceWaveform.radialLevel(samples, VoiceWaveform.RADIAL_BAR_COUNT), 0f)
        assertEquals(0f, VoiceWaveform.radialLevel(listOf(Float.NaN), 0), 0f)
        assertEquals(0f, VoiceWaveform.radialLevel(listOf(Float.POSITIVE_INFINITY), 0), 0f)
        assertEquals(0f, VoiceWaveform.radialLevel(listOf(-2f), 0), 0f)
        assertEquals(1f, VoiceWaveform.radialLevel(listOf(3f), 0), 0f)
    }

    @Test
    fun compactPanelThresholdFollowsKeyboardHeight() {
        assertTrue(isCompactVoicePanel(180f))
        assertFalse(isCompactVoicePanel(220f))
        assertFalse(isCompactVoicePanel(280f))
    }
}
