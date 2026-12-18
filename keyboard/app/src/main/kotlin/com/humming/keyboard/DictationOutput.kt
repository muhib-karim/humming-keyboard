package com.humming.keyboard

/** Dictation text-field output state machine: live composing draft vs single final commit (DictationOutputTest). */
@Suppress("LongParameterList")
class DictationOutput(
    private val field: Field,
    private val preview: (String) -> Unit,
    private val glue: String = "",
    private val live: Boolean = true,
    private val adapt: (String) -> String = { it },
    private val target: Target? = null,
    private val editorDrafts: Boolean = true,
    private val currentTarget: () -> Target? = { target },
) {
    data class Target(
        val packageName: String?,
        val fieldId: Int,
        val inputType: Int = 0,
        val fieldName: String? = null,
        val hint: String? = null,
        val generation: Long = 0,
    )
    interface Field {
        fun setComposing(text: String): Boolean
        fun commitFinal(text: String, replacesDraft: Boolean): Boolean
        fun clearComposing()
        fun abandonComposing() = Unit
    }
    enum class State { LISTENING, FINISHING, DONE }
    var state = State.LISTENING
        private set
    var commits = 0
        private set
    var draftUpdates = 0
        private set
    var lastPreview = ""
        private set
    var draft = ""
        private set
    var attached = true
        private set
    fun inOriginalField(): Boolean = target == null || currentTarget() == target
    private fun showDraft(text: String) {
        val d = if (text.isEmpty()) "" else glue + adapt(text)
        if (d == draft) return
        if (d.isEmpty()) return clearDraft()
        if (field.setComposing(d)) {
            draft = d
            draftUpdates++
        } else if (draft.isEmpty()) {
            field.abandonComposing()
        }
    }
    private fun abandonDraft() {
        if (draft.isNotEmpty()) field.abandonComposing()
        draft = ""
    }
    private fun clearDraft() {
        if (draft.isEmpty()) return
        if (inOriginalField()) field.clearComposing() else field.abandonComposing()
        draft = ""
    }
    fun onPartial(text: String) {
        if (state != State.LISTENING || !live) return
        lastPreview = text
        preview(text)
        if (attached && editorDrafts) {
            if (inOriginalField()) showDraft(text) else abandonDraft()
        }
    }
    fun detach() {
        clearDraft()
        attached = false
    }
    fun attach() {
        if (!inOriginalField()) {
            abandonDraft()
            attached = false
            return
        }
        attached = true
        if (state == State.LISTENING && live && editorDrafts) showDraft(lastPreview)
    }
    fun onStop() {
        if (state == State.LISTENING) state = State.FINISHING
    }
    fun onFinal(text: String, toField: Boolean = true): Boolean {
        if (state == State.DONE) return false
        state = State.DONE
        preview("")
        lastPreview = ""
        if (!inOriginalField()) {
            abandonDraft()
            return false
        }
        if (text.isBlank() || !toField || !attached) {
            clearDraft()
            return false
        }
        val ok = field.commitFinal(glue + adapt(text), replacesDraft = draft.isNotEmpty())
        draft = ""
        if (ok) commits++
        return ok
    }
    fun discard(): Boolean {
        state = State.DONE
        preview("")
        lastPreview = ""
        clearDraft()
        return true
    }
}
