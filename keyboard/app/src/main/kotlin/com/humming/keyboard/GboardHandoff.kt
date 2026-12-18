package com.humming.keyboard

import android.content.Context
import android.view.inputmethod.InputMethodManager

/** Hands dictation to Gboard's voice typing when installed and enabled. */
object GboardHandoff {
    const val GBOARD = "com.google.android.inputmethod.latin"
    data class Ime(val id: String, val packageName: String, val subtypeModes: List<String>)
    data class Target(val id: String, val subtypeIndex: Int?)
    fun pick(enabled: List<Ime>): Target? {
        val g = enabled.firstOrNull { it.packageName == GBOARD } ?: return null
        return Target(g.id, g.subtypeModes.indexOfFirst { it == "voice" }.takeIf { it >= 0 })
    }
    fun enabledImes(ctx: Context): List<Ime> {
        val imm = ctx.getSystemService(InputMethodManager::class.java) ?: return emptyList()
        return runCatching {
            imm.enabledInputMethodList.map { imi ->
                Ime(imi.id, imi.packageName, imm.getEnabledInputMethodSubtypeList(imi, true).map { it.mode ?: "" })
            }
        }.getOrDefault(emptyList())
    }
    fun available(ctx: Context): Boolean = pick(enabledImes(ctx)) != null
}
