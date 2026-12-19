package com.humming.keyboard

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import java.util.concurrent.atomic.AtomicBoolean

/** Acquires transient exclusive audio focus so background video/music pauses during dictation and resumes after. */
internal object DictationAudioFocus {
    class Handle internal constructor(private val manager: AudioManager, private val request: AudioFocusRequest) {
        private val released = AtomicBoolean(false)

        fun release() {
            if (released.compareAndSet(false, true)) {
                runCatching { manager.abandonAudioFocusRequest(request) }
            }
        }
    }

    internal fun buildRequest(): AudioFocusRequest {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANT)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        return AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
            .setAudioAttributes(attrs)
            .setAcceptsDelayedFocusGain(false)
            .setWillPauseWhenDucked(false)
            .setOnAudioFocusChangeListener {}
            .build()
    }

    fun acquire(ctx: Context): Handle? {
        val am = if (Prefs.pauseMedia(ctx)) ctx.getSystemService(AudioManager::class.java) else null
        val request = am?.let { buildRequest() }
        val result = if (am != null && request != null) {
            runCatching { am.requestAudioFocus(request) }.getOrNull()
        } else {
            null
        }
        val granted = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED ||
            result == AudioManager.AUDIOFOCUS_REQUEST_DELAYED
        return if (granted && am != null && request != null) Handle(am, request) else null
    }
}
