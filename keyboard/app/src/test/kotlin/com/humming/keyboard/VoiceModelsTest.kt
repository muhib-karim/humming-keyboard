package com.humming.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceModelsTest {
    @Test
    fun fastIsTheDefault() {
        assertEquals("fast", VoiceModels.byId(null).id)
        assertEquals("fast", VoiceModels.byId("nonsense").id)
        assertEquals("best", VoiceModels.byId("best").id)
    }

    @Test
    fun bestNeedsSixGigPhones() {
        assertEquals("fast", VoiceModels.resolve("best", 3_800).id) // 4 GB phone reports ~3.8 GB
        assertEquals("best", VoiceModels.resolve("best", 7_600).id)
        assertTrue(VoiceModels.fits(VoiceModels.FAST, 2_800))
        assertFalse(VoiceModels.fits(VoiceModels.BEST, 3_800))
        assertTrue(VoiceModels.fits(VoiceModels.BEST, 0)) // unknown RAM: don't block
    }

    @Test
    fun sizes() {
        assertEquals("104 MB", VoiceModels.formatBytes(VoiceModels.FAST.downloadBytes))
        assertEquals("482 MB", VoiceModels.formatBytes(VoiceModels.BEST.downloadBytes))
        assertEquals("1.3 GB", VoiceModels.formatBytes(1_300_000_000L))
    }

    @Test
    fun modelsNeedTheirFiles() {
        assertEquals(listOf("model.int8.onnx", "tokens.txt"), VoiceModels.FAST.files)
        assertEquals(4, VoiceModels.BEST.files.size)
        assertTrue(VoiceModels.BEST.werPct < VoiceModels.FAST.werPct)
    }

    @Test
    fun multilingualIsOptionalPinnedAndGatedLikeBest() {
        assertEquals(listOf("fast", "best", "multi"), VoiceModels.all.map { it.id })
        assertEquals("multi", VoiceModels.byId("multi").id)
        assertEquals("fast", VoiceModels.resolve("multi", 3_800).id)
        assertEquals("multi", VoiceModels.resolve("multi", 7_600).id)
        assertEquals("487 MB", VoiceModels.formatBytes(VoiceModels.MULTI.downloadBytes))
        assertEquals(VoiceModels.BEST.files, VoiceModels.MULTI.files)
        assertEquals(VoiceModel.Kind.NEMO_TRANSDUCER, VoiceModels.MULTI.kind)
        assertEquals(VoiceModels.all.size, VoiceModels.all.map { it.dirName }.toSet().size)
    }

    @Test
    fun offlineLanguageSupportIsIndependentOfTheKeyboardLayout() {
        assertEquals(listOf("en"), VoiceModels.languages(VoiceModels.FAST.id))
        assertEquals(listOf("en"), VoiceModels.languages(VoiceModels.BEST.id))
        val multilingual = VoiceModels.languages(VoiceModels.MULTI.id)
        assertEquals(25, multilingual.toSet().size)
        assertTrue(multilingual.containsAll(listOf("en", "fr", "de", "ru", "uk")))
        assertTrue(VoiceModels.all.none { "bn" in VoiceModels.languages(it.id) })
        assertTrue(VoiceModels.languages("unknown").isEmpty())
    }

    @Test
    fun aRamFallbackReportsTheEffectiveEnglishModel() {
        val requested = VoiceModels.MULTI
        val effective = VoiceModels.resolve(requested.id, 3_800)
        assertEquals(listOf("en"), VoiceModels.languages(effective.id))
        assertTrue("es" in VoiceModels.languages(requested.id))
    }

    @Test
    fun offlineModelEventsCannotRelabelAnActiveOrOnlineSession() {
        assertTrue(VoiceModels.canDisplayModelEvent(true, false, "fast", "fast"))
        assertFalse(VoiceModels.canDisplayModelEvent(false, false, "fast", "fast"))
        assertFalse(VoiceModels.canDisplayModelEvent(true, true, "fast", "fast"))
        assertFalse(VoiceModels.canDisplayModelEvent(true, false, "multi", "fast"))
    }

    @Test fun englishCleanupIsOffOnlyForMultilingual() {
        assertTrue(!VoiceModels.englishCleanup(VoiceModels.MULTI.id))
        val others = VoiceModels.all.filter { it.id != VoiceModels.MULTI.id }
        for (m in others) assertTrue(m.id, VoiceModels.englishCleanup(m.id))
    }

    @Test
    fun recommendedPicksBestOrMultiOnSixGigPhonesAndFastOtherwise() {
        assertEquals("fast", VoiceModels.recommended(0L, java.util.Locale.US).id)
        assertEquals("fast", VoiceModels.recommended(3_800L, java.util.Locale.GERMANY).id)
        assertEquals("best", VoiceModels.recommended(7_600L, java.util.Locale.US).id)
        assertEquals("best", VoiceModels.recommended(7_600L, java.util.Locale("bn", "BD")).id)
        assertEquals("multi", VoiceModels.recommended(7_600L, java.util.Locale.GERMANY).id)
    }

    @Test
    fun directFilesMatchModelFilesAndDiskBytes() {
        assertTrue(VoiceModels.FAST.directFiles.isEmpty())
        assertEquals(VoiceModels.FAST.downloadBytes, VoiceModels.FAST.transferBytes)
        for (m in listOf(VoiceModels.BEST, VoiceModels.MULTI)) {
            assertEquals(m.files, m.directFiles.map { it.name })
            assertEquals(m.diskBytes, m.directFiles.sumOf { it.bytes })
            assertEquals(m.diskBytes, m.transferBytes)
            assertTrue(m.directFiles.all { it.sha256.length == 64 && it.url.startsWith("https://huggingface.co/") })
        }
    }
}
