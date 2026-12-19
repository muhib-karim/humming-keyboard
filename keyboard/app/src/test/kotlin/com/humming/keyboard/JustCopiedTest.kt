/*
 * Humming (added file, Apache-2.0 like the rest of this fork).
 */
package com.humming.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JustCopiedTest {
    @Test
    fun offersFreshClipAndExpiresAfterTwoMinutes() {
        val tracker = JustCopied.Tracker()
        val created = 10_000L
        val offer = tracker.offer("https://example.com", created, created + 30_000L)
        assertNotNull(offer)
        assertEquals("https://example.com", offer!!.text)
        assertNull(tracker.offer("https://example.com", created, created + JustCopied.FRESH_MS + 1L))
    }

    @Test
    fun skipsSensitiveIncognitoPasswordAndBlankClips() {
        val tracker = JustCopied.Tracker()
        val t = 1_000L
        assertNull(tracker.offer("secret", t, t + 10L, isSensitive = true))
        assertNull(tracker.offer("secret", t, t + 10L, isIncognito = true))
        assertNull(tracker.offer("secret", t, t + 10L, isPasswordField = true))
        assertNull(tracker.offer("   ", t, t + 10L))
    }

    @Test
    fun dismissAndAcceptSuppressRepeatOffers() {
        val tracker = JustCopied.Tracker()
        val t = 5_000L
        val first = tracker.offer("hello world", t, t + 100L)!!
        tracker.dismiss(first)
        assertNull(tracker.offer("hello world", t, t + 200L))

        val second = tracker.offer("another clip", t + 1000L, t + 1100L)!!
        tracker.accept(second)
        assertNull(tracker.offer("another clip", t + 1000L, t + 1200L))
    }

    @Test
    fun previewCollapsesWhitespaceAndTruncates() {
        val preview = JustCopied.formatPreview("hello\n   world   from   humming keyboard test string")
        assertTrue(preview.length <= JustCopied.PREVIEW_MAX_CHARS)
        assertTrue(preview.endsWith("…"))
        assertTrue(!preview.contains('\n'))
    }
}
