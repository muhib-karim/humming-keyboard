package dev.patrickgold.florisboard.ime.text.gestures

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GlideLayoutPreparationTest {
    @Test
    fun slowDictionaryDoesNotHoldUpRequestsAndOldEnglishCannotReplaceNewEnglish() = runBlocking {
        val handoff = GlideLayoutPreparation<String, String>()
        val dictionaryReady = CompletableDeferred<Unit>()
        val firstEnglish = checkNotNull(handoff.request("English @ normal"))
        val delayed = launch(start = CoroutineStart.UNDISPATCHED) {
            dictionaryReady.await()
            handoff.publish(firstEnglish, "old English")
        }

        assertNull(handoff.ready)
        assertNull(handoff.request("English @ normal"))
        val german = checkNotNull(handoff.request("German @ normal"))
        val secondEnglish = checkNotNull(handoff.request("English @ normal"))
        handoff.publish(german, "German")
        assertNull(handoff.ready)
        handoff.publish(secondEnglish, "current English")
        dictionaryReady.complete(Unit)
        delayed.join()
        assertEquals("current English", handoff.ready)
    }

    @Test
    fun geometryChangeInvalidatesPreviousPreparationAndCompletedClassifier() {
        val handoff = GlideLayoutPreparation<String, String>()
        val portrait = checkNotNull(handoff.request("English @ portrait"))
        handoff.publish(portrait, "ready for portrait")
        val split = checkNotNull(handoff.request("English @ split"))
        assertNull(handoff.ready)
        handoff.publish(portrait, "late portrait")
        assertNull(handoff.ready)
        handoff.publish(split, "ready for split")
        assertEquals("ready for split", handoff.ready)
    }

    @Test
    fun disabledLayoutCannotBeRevivedByLateDictionary() {
        val handoff = GlideLayoutPreparation<String, String>()
        val pending = checkNotNull(handoff.request("English"))
        handoff.clear()
        handoff.publish(pending, "stale")
        assertNull(handoff.ready)
    }

    @Test
    fun readinessPartwayThroughPointerDoesNotAdmitIt() {
        val delivery = GlideGestureDelivery<String>()
        val readiness = GlideLayoutPreparation<String, String>()
        val loading = checkNotNull(readiness.request("layout"))
        val pointerDown = delivery.begin("editor", readiness.ready != null)
        readiness.publish(loading, "prepared")

        assertNull(pointerDown)
        val nextPointerDown = checkNotNull(delivery.begin("editor", readiness.ready != null))
        assertTrue(delivery.accepts(nextPointerDown, "editor"))
    }

    @Test
    fun resultsFromOlderSwipeOrDifferentFocusOrCaretCannotDeliver() {
        val delivery = GlideGestureDelivery<Pair<String, Int>>()
        val first = checkNotNull(delivery.begin("editor #1" to 7, ready = true))
        val second = checkNotNull(delivery.begin("editor #1" to 7, ready = true))

        assertFalse(delivery.accepts(first, "editor #1" to 7))
        assertFalse(delivery.accepts(second, "editor #2" to 7))
        assertFalse(delivery.accepts(second, "editor #1" to 3))
        assertTrue(delivery.accepts(second, "editor #1" to 7))
        delivery.invalidate()
        assertFalse(delivery.accepts(second, "editor #1" to 7))
    }
}
