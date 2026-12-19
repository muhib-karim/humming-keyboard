package com.humming.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class DeferredSegmenterTest {
    private class FakeSegmenter(override val name: String = "fake") : SpeechSegmenter {
        override var segmentsEmitted: Int = 0
        var feedCalls: Int = 0
        var lastFeedCount: Int = 0
        var flushCalls: Int = 0
        var releaseCalls: Int = 0

        override fun feed(samples: ShortArray, n: Int) {
            feedCalls++
            lastFeedCount = n
            segmentsEmitted++
        }

        override fun flush() {
            flushCalls++
        }

        override fun release() {
            releaseCalls++
        }
    }

    @Test
    fun constructionDoesNotInvokeFactory() {
        var created = 0
        val seg = DeferredSegmenter {
            created++
            FakeSegmenter()
        }
        assertEquals(0, created)
        assertEquals("silero", seg.name)
        assertEquals(0, seg.segmentsEmitted)
    }

    @Test
    fun ensureReadyAndFeedInitializeOnceAndForwardCalls() {
        var created = 0
        lateinit var fake: FakeSegmenter
        val seg = DeferredSegmenter {
            created++
            FakeSegmenter("energy").also { fake = it }
        }

        assertNotNull(seg.ensureReady())
        assertEquals(1, created)
        assertEquals("energy", seg.name)

        seg.feed(ShortArray(4), 4)
        seg.feed(ShortArray(8), 6)
        assertEquals(1, created)
        assertEquals(2, fake.feedCalls)
        assertEquals(6, fake.lastFeedCount)
        assertEquals(2, seg.segmentsEmitted)

        seg.flush()
        assertEquals(1, fake.flushCalls)

        seg.release()
        assertEquals(1, fake.releaseCalls)
        assertNull(seg.ensureReady())
    }

    @Test
    fun releaseBeforeInitSkipsFactoryCompletely() {
        var created = 0
        val seg = DeferredSegmenter {
            created++
            FakeSegmenter()
        }

        seg.release()
        assertNull(seg.ensureReady())
        seg.feed(ShortArray(4), 4)
        seg.flush()
        assertEquals(0, created)
    }

    @Test
    fun flushBeforeFeedDoesNotInitializeDelegate() {
        var created = 0
        val seg = DeferredSegmenter {
            created++
            FakeSegmenter()
        }

        seg.flush()
        assertEquals(0, created)
    }
}
