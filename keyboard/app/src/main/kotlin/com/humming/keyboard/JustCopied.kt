/*
 * Humming (added file, Apache-2.0 like the rest of this fork).
 */
package com.humming.keyboard

/** Pure tracker for the 2-minute "Paste: <preview>" fresh-copy chip in the Smartbar. */
object JustCopied {
    const val FRESH_MS = 2L * 60L * 1000L
    const val PREVIEW_MAX_CHARS = 24

    private val WS_RE = Regex("\\s+")
    private val defaultTracker = Tracker()

    data class Offer(val text: String, val preview: String, val timestampMs: Long) {
        internal val key: String get() = "$timestampMs:${text.hashCode()}"
    }

    class Tracker {
        private var dismissedKey: String? = null
        private var acceptedKey: String? = null

        @Suppress("LongParameterList")
        fun offer(
            text: String?,
            createdAtMs: Long,
            nowMs: Long,
            isSensitive: Boolean = false,
            isIncognito: Boolean = false,
            isPasswordField: Boolean = false,
        ): Offer? {
            val blocked = text.isNullOrBlank() || isSensitive || isIncognito || isPasswordField
            val stale = createdAtMs <= 0L || nowMs < createdAtMs || nowMs - createdAtMs > FRESH_MS
            val candidate = if (blocked || stale) null else Offer(text, formatPreview(text), createdAtMs)
            return candidate?.takeIf { it.key != dismissedKey && it.key != acceptedKey }
        }

        fun dismiss(offer: Offer) {
            dismissedKey = offer.key
        }

        fun accept(offer: Offer) {
            acceptedKey = offer.key
        }

        fun reset() {
            dismissedKey = null
            acceptedKey = null
        }
    }

    fun formatPreview(raw: String): String {
        val compact = WS_RE.replace(raw.trim(), " ")
        return if (compact.length > PREVIEW_MAX_CHARS) {
            compact.take(PREVIEW_MAX_CHARS - 1).trimEnd() + "…"
        } else {
            compact
        }
    }

    @Suppress("LongParameterList")
    fun offer(
        text: String?,
        createdAtMs: Long,
        nowMs: Long,
        isSensitive: Boolean = false,
        isIncognito: Boolean = false,
        isPasswordField: Boolean = false,
    ): Offer? = defaultTracker.offer(text, createdAtMs, nowMs, isSensitive, isIncognito, isPasswordField)

    fun dismiss(offer: Offer) = defaultTracker.dismiss(offer)

    fun accept(offer: Offer) = defaultTracker.accept(offer)

    fun reset() = defaultTracker.reset()
}
