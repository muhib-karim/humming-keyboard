package com.humming.keyboard

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import java.io.File

/** Humming voice settings (`Settings > Voice`). */
object Prefs {
    const val KEY_MODE = "mode"
    const val KEY_DICTIONARY = "dictionary"
    const val KEY_RETENTION = "history_retention"
    const val KEY_CLEAN = "clean_mode"
    const val KEY_ACCURACY = "accuracy_mode"
    const val KEY_FILLERS = "remove_fillers"
    const val KEY_WIFI_ONLY = "model_wifi_only"
    const val KEY_VOICE_MODEL = "voice_model"
    const val KEY_BT_MIC = "bluetooth_mic"
    const val KEY_PAUSE_MEDIA = "pause_media"
    const val KEY_INCOGNITO = "voice_incognito"
    const val KEY_LIVE_TYPING = "live_typing"
    const val KEY_ENGINE = "speech_engine"
    const val KEY_LLM_PROVIDER = "llm_provider"
    const val KEY_LLM_MODEL = "llm_model"
    const val KEY_VOICE_EDIT = "voice_edit"
    const val KEY_SOUND_CUES = "sound_cues"
    const val KEY_BANGLA_SCRIPT = "voice_bangla_script"
    const val ENGINE_OFFLINE = "offline"
    const val ENGINE_ONLINE = "online"
    const val MODE_DEVICE = "device"
    const val MODE_MOCK = "mock"

    @Volatile
    var currentPackage: String? = null
    fun get(ctx: Context): SharedPreferences = ctx.getSharedPreferences("humming", Context.MODE_PRIVATE)
    private fun bool(ctx: Context, key: String, def: Boolean): Boolean = get(ctx).getBoolean(key, def)
    private fun str(ctx: Context, key: String, def: String): String = get(ctx).getString(key, def) ?: def
    fun mode(ctx: Context): String {
        val debuggable = (ctx.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        return resolveMode(get(ctx).getString(KEY_MODE, null), debuggable)
    }
    fun resolveMode(saved: String?, debuggable: Boolean): String =
        if (saved == MODE_MOCK && debuggable) MODE_MOCK else MODE_DEVICE
    fun setMode(ctx: Context, mode: String) = set(ctx, KEY_MODE, mode)
    fun dictionary(ctx: Context): List<String> = AppVocabulary.select(dictionaryText(ctx).lines(), currentPackage)
    fun replacements(ctx: Context): List<Pair<String, String>> =
        AppVocabulary.replacements(dictionaryText(ctx).lines(), currentPackage)
    fun removeFillers(ctx: Context): Boolean = bool(ctx, KEY_FILLERS, true)
    fun cleanMode(ctx: Context): Boolean = bool(ctx, KEY_CLEAN, true)
    fun voiceEdit(ctx: Context): Boolean = bool(ctx, KEY_VOICE_EDIT, true)
    fun soundCues(ctx: Context): Boolean = bool(ctx, KEY_SOUND_CUES, false)
    fun banglaScript(ctx: Context): Boolean = bool(ctx, KEY_BANGLA_SCRIPT, true)
    fun accuracyMode(ctx: Context): Boolean = bool(ctx, KEY_ACCURACY, false)
    fun wifiOnly(ctx: Context): Boolean = bool(ctx, KEY_WIFI_ONLY, true)
    fun savedVoiceModel(ctx: Context): String? = get(ctx).getString(KEY_VOICE_MODEL, null)
    fun voiceModel(ctx: Context): String =
        savedVoiceModel(ctx) ?: VoiceModels.recommended(ModelStore.totalRamMb(ctx), ctx.keyboardLocale()).id
    fun bluetoothMic(ctx: Context): Boolean = bool(ctx, KEY_BT_MIC, true)
    fun pauseMedia(ctx: Context): Boolean = bool(ctx, KEY_PAUSE_MEDIA, true)
    fun voiceIncognito(ctx: Context): Boolean = bool(ctx, KEY_INCOGNITO, false)
    fun dictionaryText(ctx: Context): String = str(ctx, KEY_DICTIONARY, "")
    fun liveTyping(ctx: Context): Boolean = bool(ctx, KEY_LIVE_TYPING, true)
    fun retention(ctx: Context): String {
        val prefs = get(ctx)
        prefs.getString(KEY_RETENTION, null)?.let { return it }
        val history = File(ctx.filesDir, "history.json")
        val chosen = if (history.isFile && history.length() > 2) HistoryRetention.FOREVER else HistoryRetention.DEFAULT
        prefs.edit().putString(KEY_RETENTION, chosen).apply()
        return chosen
    }
    fun engine(ctx: Context): String =
        if (get(ctx).getString(KEY_ENGINE, ENGINE_OFFLINE) == ENGINE_ONLINE) ENGINE_ONLINE else ENGINE_OFFLINE
    fun set(ctx: Context, key: String, value: Boolean) = get(ctx).edit().putBoolean(key, value).apply()
    fun set(ctx: Context, key: String, value: String) = get(ctx).edit().putString(key, value).apply()
}
