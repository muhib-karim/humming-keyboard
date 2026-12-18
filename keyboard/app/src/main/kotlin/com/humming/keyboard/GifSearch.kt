package com.humming.keyboard

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Opt-in online GIF search via Openverse (off by default, keyless, HTTPS-only). */
object GifSearch {
    const val API = "https://api.openverse.org/v1/images/"
    const val USER_AGENT = "HummingKeyboard/1.2 (open-source Android keyboard)"
    const val MAX_GIF_BYTES = 6L * 1024 * 1024
    const val MAX_PAGE_SIZE = 20
    private const val TIMEOUT_MS = 8000
    private val json = Json { ignoreUnknownKeys = true }
    data class Gif(
        val id: String,
        val title: String,
        val url: String,
        val thumbnail: String,
        val license: String,
        val creator: String,
        val source: String,
    ) {
        val credit: String
            get() = listOf(licenseName(license), creator, source).filter { it.isNotBlank() }.joinToString(" \u00B7 ")
    }
    fun licenseName(code: String): String = when (code.lowercase()) {
        "cc0" -> "CC0"
        "pdm" -> "Public domain"
        "" -> ""
        else -> "CC " + code.uppercase().replace('-', ' ')
    }
    fun allowed(enabled: Boolean, incognito: Boolean, allowInIncognito: Boolean): Boolean =
        enabled && (!incognito || allowInIncognito)
    fun queryUrl(query: String, page: Int = 1, pageSize: Int = MAX_PAGE_SIZE): String {
        val q = URLEncoder.encode(query.trim().take(80), "UTF-8")
        val size = pageSize.coerceIn(1, MAX_PAGE_SIZE)
        return "$API?q=$q&extension=gif&license=cc0,pdm,by&mature=false&page_size=$size&page=$page"
    }
    fun parse(body: String): List<Gif> {
        val root = runCatching { json.parseToJsonElement(body) }.getOrNull() as? JsonObject ?: return emptyList()
        val results = root["results"] as? JsonArray ?: return emptyList()
        return results.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            fun s(k: String) = o[k]?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() } ?: ""
            val url = s("url")
            val size = o["filesize"]?.let { runCatching { it.jsonPrimitive.intOrNull }.getOrNull() }
            if (!url.startsWith("https://") || (size != null && size > MAX_GIF_BYTES)) return@mapNotNull null
            Gif(s("id"), s("title"), url, s("thumbnail").ifEmpty { url }, s("license"), s("creator"), s("source"))
        }
    }
    private fun open(url: String): HttpURLConnection {
        require(url.startsWith("https://")) { "https only" }
        return (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", USER_AGENT)
        }
    }
    fun search(query: String): List<Gif> = searchOrNull(query) ?: emptyList()
    fun searchOrNull(query: String): List<Gif>? {
        if (query.isBlank()) return emptyList()
        return runCatching {
            val c = open(queryUrl(query))
            try {
                if (c.responseCode != 200) null else parse(c.inputStream.bufferedReader().use { it.readText() })
            } finally {
                c.disconnect()
            }
        }.getOrNull()
    }
    fun download(url: String, out: File, limit: Long = MAX_GIF_BYTES): Boolean = runCatching {
        val c = open(url)
        try {
            if (c.responseCode != 200) return false
            c.inputStream.use { input -> out.outputStream().use { input.copyBounded(it, limit, 64 * 1024) } }
            out.length() > 0
        } finally {
            c.disconnect()
        }
    }.getOrElse {
        out.delete()
        false
    }
}
