package com.humming.keyboard

/** Fixed when the user taps the mic. Changing preferences does not change a running session. */
internal enum class DictationRoute(val label: String) {
    ON_DEVICE("On-device"),
    CONNECTED("Connected"),
    TEST("Test mode"),
    ;

    fun canStart(sensitiveEditor: Boolean, privateSession: Boolean): Boolean =
        !sensitiveEditor && (this != CONNECTED || !privateSession)

    fun canSendText(providerChosenAtStart: Boolean, privateSession: Boolean): Boolean =
        this == CONNECTED && providerChosenAtStart && !privateSession
    companion object {
        fun select(connected: Boolean, mock: Boolean): DictationRoute = when {
            connected -> CONNECTED
            mock -> TEST
            else -> ON_DEVICE
        }
    }
}

/** One in-memory draft, never written to disk, History, the clipboard, or UI state. */
internal class DictationRecovery(private val now: () -> Long) {
    private data class Draft(val text: String, val packageName: String, val until: Long)
    private var draft: Draft? = null
    fun offer(text: String, packageName: String?, keepPrivate: Boolean): Boolean {
        clear()
        val validPkg = packageName?.takeIf { !keepPrivate && it.isNotBlank() }
        val validText = text.isNotBlank() && text.length <= MAX_CHARS
        if (validPkg != null && validText) draft = Draft(text, validPkg, now() + TTL_MS)
        return validPkg != null && validText
    }
    fun visible(packageName: String?, keepPrivate: Boolean): Boolean {
        if (keepPrivate || (draft?.until ?: Long.MAX_VALUE) <= now()) clear()
        return draft?.packageName?.let { it == packageName } == true
    }
    fun insert(
        packageName: String?,
        keepPrivate: Boolean,
        hasCursor: Boolean,
        commit: (String) -> Insertion,
    ): Insertion {
        val text = if (visible(packageName, keepPrivate) && hasCursor) draft?.text else null
        return if (text == null) {
            Insertion.NOT_ATTEMPTED
        } else {
            commit(text).also { if (it != Insertion.NOT_ATTEMPTED) clear() }
        }
    }
    fun clear() {
        draft = null
    }
    enum class Insertion { INSERTED, NOT_ATTEMPTED, UNCERTAIN }
    companion object {
        const val TTL_MS = 90_000L
        private const val MAX_CHARS = 24_000
    }
}

/** Bounded read of the original editor; any observed change permanently invalidates its write. */
internal class DictationCursorGuard(private val before: String, private val after: String, private val position: Int) {
    private var valid = true
    fun observeCursor(start: Int, end: Int) {
        valid = valid && start == position && end == position
    }
    fun check(live: DictationCaret): Boolean = (live as? DictationCaret.Collapsed).let {
        check(it?.before, it?.after, it != null, it?.position ?: -1)
    }
    fun check(actualBefore: String?, actualAfter: String?, hasCursor: Boolean, currentPosition: Int): Boolean {
        valid = valid && hasCursor && position == currentPosition && actualBefore == before && actualAfter == after
        return valid
    }
    companion object {
        const val CONTEXT_CHARS = 64
    }
}
