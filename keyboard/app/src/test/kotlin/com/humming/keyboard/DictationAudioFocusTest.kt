package com.humming.keyboard

import android.app.Application
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DictationAudioFocusTest {
    private val ctx: Context = RuntimeEnvironment.getApplication()

    @Before
    fun resetPrefs() {
        Prefs.get(ctx).edit().clear().commit()
    }

    @Test
    fun buildsTransientExclusiveAssistantSpeechRequest() {
        val req = DictationAudioFocus.buildRequest()
        assertEquals(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE, req.focusGain)
        assertEquals(AudioAttributes.USAGE_ASSISTANT, req.audioAttributes.usage)
        assertEquals(AudioAttributes.CONTENT_TYPE_SPEECH, req.audioAttributes.contentType)
    }

    @Test
    fun acquireRespectsPreferenceAndReleaseIsIdempotent() {
        val handle = DictationAudioFocus.acquire(ctx)
        assertNotNull("default setting acquires transient focus", handle)
        handle?.release()
        handle?.release()

        Prefs.set(ctx, Prefs.KEY_PAUSE_MEDIA, false)
        assertNull("disabled preference skips audio focus", DictationAudioFocus.acquire(ctx))
    }
}
