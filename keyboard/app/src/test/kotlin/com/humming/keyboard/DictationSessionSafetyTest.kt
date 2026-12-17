package com.humming.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DictationSessionSafetyTest {
    @Test
    fun onDeviceCanNeverSendTextEvenIfAStoredCloudKeyExists() {
        val local = DictationRoute.select(connected = false, mock = false)
        assertEquals(DictationRoute.ON_DEVICE, local)
        assertFalse(local.canSendText(providerChosenAtStart = true, privateSession = false))
        assertFalse(DictationRoute.TEST.canSendText(providerChosenAtStart = true, privateSession = false))
        assertTrue(DictationRoute.CONNECTED.canSendText(providerChosenAtStart = true, privateSession = false))
        assertFalse(DictationRoute.CONNECTED.canSendText(providerChosenAtStart = false, privateSession = false))
        assertFalse(DictationRoute.CONNECTED.canSendText(providerChosenAtStart = true, privateSession = true))
    }

    @Test
    fun sensitiveEditorDisablesEveryEngineAndIncognitoNeverUsesConnectedAudio() {
        DictationRoute.entries.forEach { assertFalse(it.canStart(sensitiveEditor = true, privateSession = true)) }
        assertFalse(DictationRoute.CONNECTED.canStart(sensitiveEditor = false, privateSession = true))
        assertTrue(DictationRoute.ON_DEVICE.canStart(sensitiveEditor = false, privateSession = true))
        assertTrue(DictationRoute.CONNECTED.canStart(sensitiveEditor = false, privateSession = false))
    }

    @Test
    fun focusChangeOnlyOffersAnExplicitSameAppInsertionAndNeverOverwritesSelection() {
        val recovery = DictationRecovery { 1L }
        val commits = mutableListOf<String>()
        val record = { text: String ->
            commits.add(text)
            DictationRecovery.Insertion.INSERTED
        }
        assertTrue(recovery.offer("বাংলায় বলছি", "example.original", keepPrivate = false))
        assertFalse(recovery.visible("example.other", keepPrivate = false))
        assertEquals(
            DictationRecovery.Insertion.NOT_ATTEMPTED,
            recovery.insert("example.other", keepPrivate = false, hasCursor = true, commit = record),
        )
        assertEquals(
            DictationRecovery.Insertion.NOT_ATTEMPTED,
            recovery.insert("example.original", keepPrivate = false, hasCursor = false, commit = record),
        )
        assertTrue(commits.isEmpty())
        assertEquals(
            DictationRecovery.Insertion.INSERTED,
            recovery.insert("example.original", keepPrivate = false, hasCursor = true, commit = record),
        )
        assertEquals(
            DictationRecovery.Insertion.NOT_ATTEMPTED,
            recovery.insert("example.original", keepPrivate = false, hasCursor = true, commit = record),
        )
        assertEquals(listOf("বাংলায় বলছি"), commits)
    }

    @Test
    fun privacyExpiryDiscardAndUncertainCommitIrreversiblyPurgeDraft() {
        var now = 10L
        val result = DictationRecovery { now }
        assertFalse(result.offer("private", "example.editor", keepPrivate = true))
        assertTrue(result.offer("draft", "example.editor", keepPrivate = false))
        assertFalse(result.visible("example.editor", keepPrivate = true))
        assertFalse(result.visible("example.editor", keepPrivate = false))

        assertTrue(result.offer("draft", "example.editor", keepPrivate = false))
        now += DictationRecovery.TTL_MS
        assertFalse(result.visible("example.editor", keepPrivate = false))

        assertTrue(result.offer("draft", "example.editor", keepPrivate = false))
        result.clear()
        assertFalse(result.visible("example.editor", keepPrivate = false))

        assertTrue(result.offer("draft", "example.editor", keepPrivate = false))
        assertEquals(
            DictationRecovery.Insertion.UNCERTAIN,
            result.insert("example.editor", keepPrivate = false, hasCursor = true) {
                DictationRecovery.Insertion.UNCERTAIN
            },
        )
        assertFalse(result.visible("example.editor", keepPrivate = false))
    }

    @Test
    fun previewDeliversThirtyUpdatesWithoutAnyEditorWriteBeforeStop() {
        val current = DictationOutput.Target("example.editor", 42, generation = 1)
        val oldEditor = CountingField()
        val newEditor = CountingField()
        val old = DictationOutput(oldEditor, {}, target = current)
        val previews = mutableListOf<String>()
        val revised = DictationOutput(newEditor, { previews.add(it) }, target = current, editorDrafts = false)
        repeat(30) {
            old.onPartial("partial $it")
            revised.onPartial("partial $it")
        }
        assertEquals(30, oldEditor.composingWrites)
        assertEquals(30, previews.size)
        assertEquals(0, newEditor.composingWrites)
        assertEquals(0, newEditor.commits)
        revised.onStop()
        assertTrue(revised.onFinal("final words"))
        assertFalse(revised.onFinal("late duplicate"))
        assertEquals(1, newEditor.commits)
    }

    @Test
    fun previewCancelAndChangedGenerationNeverWriteToTheEditor() {
        val origin = DictationOutput.Target("example.editor", 42, generation = 1)
        var focus = origin
        val field = CountingField()
        val start = {
            DictationOutput(field, {}, target = origin, editorDrafts = false) { focus }
        }
        val cancelled = start()
        cancelled.onPartial("draft")
        assertTrue(cancelled.discard())
        assertFalse(cancelled.onFinal("late result"))
        val moved = start()
        moved.onPartial("draft")
        focus = origin.copy(generation = 2)
        moved.onStop()
        assertFalse(moved.onFinal("late result"))
        assertEquals(0, field.composingWrites)
        assertEquals(0, field.commits)
    }

    private class CountingField : DictationOutput.Field {
        var composingWrites = 0
        var commits = 0

        override fun setComposing(text: String): Boolean {
            composingWrites++
            return true
        }

        override fun commitFinal(text: String, replacesDraft: Boolean): Boolean {
            commits++
            return true
        }

        override fun clearComposing() = Unit
    }

    @Test
    fun anyUnownedTypingOrCaretMovePermanentlyDisarmsFinalWrites() {
        val guard = DictationCursorGuard("Hi,", " ending", position = 3)
        assertTrue(guard.check("Hi,", " ending", hasCursor = true, currentPosition = 3))
        assertFalse(guard.check("Hi, typed", " ending", hasCursor = true, currentPosition = 9))
        assertFalse(guard.check("Hi,", " ending", hasCursor = true, currentPosition = 3))

        val moved = DictationCursorGuard("", "", position = 0)
        assertFalse(moved.check(null, "", hasCursor = true, currentPosition = 0))
        assertFalse(moved.check("", "", hasCursor = true, currentPosition = 0))
    }
}
