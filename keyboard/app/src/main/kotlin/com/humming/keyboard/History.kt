package com.humming.keyboard

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Retention rule for local history (HistoryRetentionTest). */
object HistoryRetention {
    const val FOREVER = "forever"
    const val MONTH = "month"
    const val WEEK = "week"
    const val DAY = "day"
    const val NEVER = "never"
    const val DEFAULT = MONTH
    val ALL =
        listOf(FOREVER to "Forever", MONTH to "1 month", WEEK to "1 week", DAY to "24 hours", NEVER to "Never save")
    private const val DAY_MS = 24L * 60 * 60 * 1000
    fun cutoff(nowMs: Long, setting: String): Long? = when (setting) {
        MONTH -> nowMs - 30 * DAY_MS
        WEEK -> nowMs - 7 * DAY_MS
        DAY -> nowMs - DAY_MS
        NEVER -> Long.MAX_VALUE
        else -> null
    }
    fun keep(createdMs: Long, nowMs: Long, setting: String): Boolean =
        cutoff(nowMs, setting)?.let { createdMs >= it } ?: true
}
data class HistoryEntry(
    val id: Long,
    val timeMs: Long,
    val text: String,
    val engine: String,
    val ms: Long,
    val audioSeconds: Double,
)

/** Local-only dictation history and audio clips in app-private storage. */
class HistoryStore(private val ctx: Context) {
    companion object {
        private val LOCK = Any()
    }
    private val file = File(ctx.filesDir, "history.json")
    private val audioDir = File(ctx.filesDir, "history_audio")
    fun all(): List<HistoryEntry> = synchronized(LOCK) {
        if (!file.isFile) return emptyList()
        runCatching {
            val arr = JSONArray(file.readText())
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                HistoryEntry(
                    o.getLong("id"),
                    o.getLong("time"),
                    o.getString("text"),
                    o.optString("engine"),
                    o.optLong("ms"),
                    o.optDouble("audio_s", 0.0),
                )
            }.sortedByDescending { it.timeMs }
        }.getOrDefault(emptyList())
    }
    fun add(text: String, engine: String, ms: Long, clip: AudioClip): HistoryEntry? = synchronized(LOCK) {
        if (Prefs.retention(ctx) == HistoryRetention.NEVER) return null
        val now = System.currentTimeMillis()
        prune(now)
        val entry = HistoryEntry(now, now, text, engine, ms, clip.durationSeconds)
        audioDir.mkdirs()
        runCatching { audioFile(entry.id).writeBytes(clip.pcm16le) }
        save(all() + entry)
        entry
    }
    fun update(id: Long, text: String, engine: String, ms: Long) {
        synchronized(LOCK) {
            save(all().map { if (it.id == id) it.copy(text = text, engine = engine, ms = ms) else it })
        }
    }
    fun delete(id: Long) {
        synchronized(LOCK) {
            audioFile(id).delete()
            save(all().filter { it.id != id })
        }
    }
    fun audio(id: Long): AudioClip? =
        audioFile(id).takeIf { it.isFile }?.let { AudioClip(it.readBytes(), WavRecorder.SAMPLE_RATE) }
    fun prune(nowMs: Long = System.currentTimeMillis()) {
        synchronized(LOCK) {
            val setting = Prefs.retention(ctx)
            val entries = all()
            val kept = entries.filter { HistoryRetention.keep(it.timeMs, nowMs, setting) }
                .sortedByDescending { it.timeMs }
                .take(500)
            if (kept.size != entries.size) save(kept)
            val keptIds = kept.map { "${it.id}.pcm" }.toSet()
            audioDir.listFiles()?.filter { it.name !in keptIds }?.forEach { it.delete() }
        }
    }
    fun deleteAll() {
        synchronized(LOCK) {
            file.delete()
            File(file.path + ".tmp").delete()
            audioDir.deleteRecursively()
        }
    }
    private fun audioFile(id: Long) = File(audioDir, "$id.pcm")
    private fun save(entries: List<HistoryEntry>) {
        val arr = JSONArray()
        entries.sortedByDescending { it.timeMs }.take(500).forEach { e ->
            arr.put(
                JSONObject().put("id", e.id).put("time", e.timeMs).put("text", e.text).put("engine", e.engine)
                    .put("ms", e.ms).put("audio_s", e.audioSeconds),
            )
        }
        file.writeAtomic(arr.toString())
    }
}
