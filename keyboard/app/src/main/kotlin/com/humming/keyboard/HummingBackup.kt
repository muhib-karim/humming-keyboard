package com.humming.keyboard

import android.content.Context
import java.io.File

/** Exports/imports Humming settings, learned-word files, and keyboard background inside backups. */
object HummingBackup {
    private const val DIR = "humming"
    private const val PREFS = "humming_prefs.tsv"
    private val FILES = listOf("predict_user.tsv") + listOf("de", "es", "fr", "it", "pt").map { "predict_user_$it.tsv" }
    fun export(ctx: Context, workspaceFilesDir: File) {
        runCatching {
            val out = File(workspaceFilesDir, DIR).apply { mkdirs() }
            File(out, PREFS).writeText(serialize(Prefs.get(ctx).all))
            FILES.mapNotNull { File(ctx.filesDir, it).takeIf(File::exists) }
                .forEach { it.copyTo(File(out, it.name), overwrite = true) }
            KeyboardBackground.files(ctx).forEach { it.copyTo(File(out, it.name), overwrite = true) }
        }
    }
    fun import(ctx: Context, workspaceFilesDir: File) {
        runCatching {
            val dir = File(workspaceFilesDir, DIR)
            if (!dir.isDirectory) return
            File(dir, PREFS).takeIf { it.exists() }?.let { f ->
                val e = Prefs.get(ctx).edit()
                for ((k, v) in parse(f.readText())) {
                    when (v) {
                        is Boolean -> e.putBoolean(k, v)
                        is Int -> e.putInt(k, v)
                        is Long -> e.putLong(k, v)
                        is Float -> e.putFloat(k, v)
                        is String -> e.putString(k, v)
                    }
                }
                e.apply()
            }
            FILES.mapNotNull { File(dir, it).takeIf(File::exists) }
                .forEach { it.copyTo(File(ctx.filesDir, it.name), overwrite = true) }
            dir.listFiles()?.filter { it.name.startsWith("keyboard_background") }
                ?.forEach { it.copyTo(File(ctx.filesDir, it.name), overwrite = true) }
        }
    }
    fun serialize(all: Map<String, *>): String = buildString {
        for ((k, v) in all.toSortedMap()) {
            val t = when (v) {
                is Boolean -> "b"
                is Int -> "i"
                is Long -> "l"
                is Float -> "f"
                is String -> "s"
                else -> null
            }
            if (t != null) append(t).append('\t').append(esc(k)).append('\t').append(esc(v.toString())).append('\n')
        }
    }
    fun parse(text: String): Map<String, Any> = buildMap {
        for (line in text.lines()) {
            val p = line.split('\t')
            if (p.size != 3) continue
            val s = unesc(p[2])
            val v: Any = when (p[0]) {
                "b" -> s.toBooleanStrictOrNull() ?: continue
                "i" -> s.toIntOrNull() ?: continue
                "l" -> s.toLongOrNull() ?: continue
                "f" -> s.toFloatOrNull() ?: continue
                "s" -> s
                else -> continue
            }
            put(unesc(p[1]), v)
        }
    }
    private fun esc(s: String) = s.replace("\\", "\\\\").replace("\n", "\\n").replace("\t", "\\t")
    private fun unesc(s: String): String = buildString {
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                val next = when (s[i + 1]) {
                    'n' -> '\n'
                    't' -> '\t'
                    else -> s[i + 1]
                }
                append(next)
                i += 2
            } else {
                append(c)
                i++
            }
        }
    }
}
