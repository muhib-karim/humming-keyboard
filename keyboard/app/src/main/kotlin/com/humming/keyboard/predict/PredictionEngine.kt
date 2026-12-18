package com.humming.keyboard.predict

import android.content.Context
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** Loads per-language predictors once per process from bundled assets and user storage. */
object PredictionEngine {
    val LANGUAGES = listOf("en", "de", "es", "fr", "it", "pt")
    private val instances = ConcurrentHashMap<String, Predictor>()

    @Volatile private var lastSave = 0L

    @Volatile private var emoji: Map<String, String>? = null
    fun languageFor(localeTag: String?): String? =
        (localeTag?.substringBefore('-')?.substringBefore('_')?.lowercase(Locale.ROOT) ?: "en")
            .takeIf { it in LANGUAGES }
    fun loaded(lang: String = "en"): Predictor? = instances[lang]
    fun get(ctx: Context, lang: String = "en"): Predictor {
        instances[lang]?.let { return it }
        synchronized(this) {
            instances[lang]?.let { return it }
            val app = ctx.applicationContext
            val lexicon = app.assets.open("predict/lexicon_$lang.tsv").bufferedReader().useLines { Lexicon.parse(it) }
            val ngrams = runCatching { Ngrams(app.assets.open("predict/ngrams_$lang.tsv").use { it.readBytes() }) }
                .getOrElse { Ngrams(ByteArray(0)) }
            val neural = runCatching {
                HummingLm(app.assets.open("predict/hlm_$lang.bin").use { it.readBytes() })
            }.getOrNull()
            return Predictor(lexicon, ngrams, UserModel(userFile(app, lang)), neural).also { instances[lang] = it }
        }
    }
    fun emoji(ctx: Context): Map<String, String> = emoji ?: runCatching {
        ctx.applicationContext.assets.open("predict/emoji_en.tsv").bufferedReader().useLines { lines ->
            lines.mapNotNull { l ->
                l.indexOf('\t').takeIf { it > 0 }?.let { l.substring(0, it) to l.substring(it + 1) }
            }.toMap()
        }
    }.getOrDefault(emptyMap()).also { emoji = it }
    fun userFile(ctx: Context, lang: String = "en"): File =
        File(ctx.applicationContext.filesDir, if (lang == "en") "predict_user.tsv" else "predict_user_$lang.tsv")
    fun userFiles(ctx: Context): List<File> = LANGUAGES.map { userFile(ctx, it) }
    fun saveSoon(force: Boolean = false) {
        val all = instances.values.toList()
        if (all.isEmpty()) return
        val now = System.currentTimeMillis()
        if (force || now - lastSave > 15_000) {
            lastSave = now
            if (force) {
                Thread({ all.forEach { it.user.save() } }, "humming-predict-save").start()
            } else {
                all.forEach { it.user.save() }
            }
        }
    }
}
