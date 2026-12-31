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
        assertEquals("fast", VoiceModels.resolve("best", 3_800, java.util.Locale.US).id) // 4 GB phone reports ~3.8 GB
        assertEquals("best", VoiceModels.resolve("best", 7_600, java.util.Locale.US).id)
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
        val legacy = VoiceModels.all.filter { it.kind != VoiceModel.Kind.TINYASR }.map { it.id }
        assertEquals(listOf("fast", "best", "multi"), legacy)
        assertEquals("multi", VoiceModels.byId("multi").id)
        assertEquals("fast", VoiceModels.resolve("multi", 3_800, java.util.Locale.US).id)
        assertEquals("multi", VoiceModels.resolve("multi", 7_600, java.util.Locale.US).id)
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
        val legacy = VoiceModels.all.filter { it.kind != VoiceModel.Kind.TINYASR }
        assertTrue(legacy.none { "bn" in VoiceModels.languages(it.id) })
        assertTrue("bn" in VoiceModels.languages("tinyasr-bn"))
        assertTrue(VoiceModels.languages("unknown").isEmpty())
    }

    @Test
    fun aRamFallbackReportsTheEffectiveEnglishModel() {
        val requested = VoiceModels.MULTI
        val effective = VoiceModels.resolve(requested.id, 3_800, java.util.Locale.US)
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
        val others = VoiceModels.all.filter { it.id != VoiceModels.MULTI.id && it.kind != VoiceModel.Kind.TINYASR }
        for (m in others) assertTrue(m.id, VoiceModels.englishCleanup(m.id))
        for (m in VoiceModels.all.filter { it.kind == VoiceModel.Kind.TINYASR }) {
            assertTrue(m.id, !VoiceModels.englishCleanup(m.id))
        }
    }

    @Test
    fun recommendedFollowsRamAndLanguage() {
        // English: Best on 6 GB, Fast on mid-range, TinyASR's English pack on the smallest phones; unknown RAM is safe.
        assertEquals("fast", VoiceModels.recommended(0L, java.util.Locale.US).id)
        assertEquals("fast", VoiceModels.recommended(3_000L, java.util.Locale.US).id)
        assertEquals("best", VoiceModels.recommended(7_600L, java.util.Locale.US).id)
        assertEquals("tinyasr-en-es-it-pt", VoiceModels.recommended(2_000L, java.util.Locale.US).id)
        // European languages: Multilingual when the RAM is there, else the TinyASR pack naming the language.
        assertEquals("multi", VoiceModels.recommended(7_600L, java.util.Locale.GERMANY).id)
        assertEquals("tinyasr-fr-de", VoiceModels.recommended(3_800L, java.util.Locale.GERMANY).id)
        assertEquals("tinyasr-en-es-it-pt", VoiceModels.recommended(3_800L, java.util.Locale("es", "ES")).id)
        // Other languages always go to their TinyASR pack, at any RAM.
        assertEquals("tinyasr-bn", VoiceModels.recommended(7_600L, java.util.Locale("bn", "BD")).id)
        assertEquals("tinyasr-bn", VoiceModels.recommended(3_800L, java.util.Locale("bn", "BD")).id)
        assertEquals("tinyasr-zh", VoiceModels.recommended(7_600L, java.util.Locale.CHINESE).id)
    }

    @Test
    fun resolveFallsBackToTheHardwareAwareChoice() {
        assertEquals("tinyasr-fr-de", VoiceModels.resolve("multi", 3_800L, java.util.Locale.GERMANY).id)
        assertEquals("fast", VoiceModels.resolve("multi", 3_800L, java.util.Locale.US).id)
    }

    @Test
    fun tinyAsrPacksShowEveryLanguageAndASummary() {
        val bn = VoiceModels.byId("tinyasr-bn")
        assertEquals("Bengali", bn.packTitle())
        assertEquals("Single language · 38 MB", bn.packSummary())
        val en = VoiceModels.byId("tinyasr-en-es-it-pt")
        assertEquals("English, Spanish, Italian, Portuguese", en.packTitle())
        assertEquals("4 languages, auto-detects · 38 MB", en.packSummary())
        assertEquals(
            "Bulgarian, Serbian, Croatian, Bosnian, Slovenian, Macedonian",
            VoiceModels.byId("tinyasr-bg-sr-hr-bs-sl-mk").packTitle(),
        )
    }

    @Test
    fun installedModelsWinWhenSwitchingKeyboards() {
        val multiOnly = { m: VoiceModel -> m.id == "multi" }
        assertEquals(
            "multi",
            VoiceModels.forLanguage(VoiceModels.byId("tinyasr-bn"), "en", 7_600, multiOnly).id,
        )
        assertEquals(
            "best",
            VoiceModels.forLanguage(VoiceModels.byId("tinyasr-bn"), "en", 7_600) { false }.id,
        )
        assertEquals("multi", bestInstalledFor("en", 7_600) { it.id == "multi" }?.id)
        assertEquals("fast", bestInstalledFor("en", 3_000) { it.id == "fast" }?.id)
        assertEquals(null, bestInstalledFor("en", 3_000) { false })
        assertEquals("best", bestInstalledFor("en", 7_600) { it.id == "best" || it.id == "multi" }?.id)
        assertEquals("multi", bestInstalledFor("en", 7_600) { it.id == "multi" || it.id == "fast" }?.id)
    }

    @Test
    fun theKeyboardLanguageWinsWhenTheChosenModelCannotRecognizeIt() {
        assertEquals("tinyasr-bn", VoiceModels.forLanguage(VoiceModels.FAST, "bn", 3_800).id)
        assertEquals("tinyasr-bn", VoiceModels.forLanguage(VoiceModels.BEST, "bn", 7_600).id)
        assertEquals("fast", VoiceModels.forLanguage(VoiceModels.byId("tinyasr-bn"), "en", 3_000).id)
        assertEquals("best", VoiceModels.forLanguage(VoiceModels.byId("tinyasr-bn"), "en", 7_600).id)
        assertEquals("multi", VoiceModels.forLanguage(VoiceModels.FAST, "de", 7_600).id)
        assertEquals("tinyasr-fr-de", VoiceModels.forLanguage(VoiceModels.FAST, "de", 3_800).id)
        // A chosen model that already supports the keyboard language is kept.
        assertEquals("best", VoiceModels.forLanguage(VoiceModels.BEST, "en", 7_600).id)
        assertEquals("tinyasr-bn", VoiceModels.forLanguage(VoiceModels.byId("tinyasr-bn"), "bn", 3_800).id)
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

    @Test
    fun tinyAsrCatalogIsPinnedAndComplete() {
        val tiny = VoiceModels.all.filter { it.kind == VoiceModel.Kind.TINYASR }
        assertEquals(38, tiny.size)
        assertEquals(38, tiny.map { it.id }.toSet().size)
        for (m in tiny) {
            assertTrue(m.id.startsWith("tinyasr-"))
            assertEquals(m.files, m.directFiles.map { it.name.removeSuffix(".gz") })
            assertEquals(m.downloadBytes, m.directFiles.sumOf { it.bytes })
            assertTrue(m.diskBytes > m.downloadBytes)
            assertTrue(m.url.startsWith("https://huggingface.co/TelegramMessenger/TinyASR/resolve/"))
            assertTrue(m.directFiles.all { it.sha256.length == 64 })
            assertEquals(if (m.languages.size > 1) 3 else 2, m.directFiles.size)
        }
        val bn = VoiceModels.byId("tinyasr-bn")
        assertEquals(listOf("bn"), bn.languages)
        assertTrue(!VoiceModels.englishCleanup(bn.id))
    }
}
