package com.humming.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.GZIPInputStream

class EnglishBanglaTest {
    private val dictionary by lazy {
        val asset = findAsset()
        GZIPInputStream(asset.inputStream()).bufferedReader(Charsets.UTF_8).useLines {
            EnglishBangla.parseDictionary(it)
        }
    }

    private fun t(text: String) = EnglishBangla.transliterateLatinWords(text, dictionary)

    @Test fun banglaKeyboardModeTurnEnglishIntoPhoneticBangla() {
        assertEquals(
            "ইন দ্য ফোনেটিক ইন বাংলা কিবোর্ড",
            t("in the phonetic in Bangla keyboard"),
        )
        assertEquals(
            "হাউ ডাজ দ্য আউটপুট কাম",
            t("how does the output come"),
        )
        assertEquals("ফোন কিবোর্ড হ্যালো ওয়ারল্ড", t("phone keyboard hello world"))
    }

    @Test fun mixedBanglaAndEnglishKeepsBanglaAndConvertsEnglishWords() {
        assertEquals("আমি ইংলিশ বলি", t("আমি English বলি"))
        assertEquals(
            "আই অ্যাম স্পিকিং ইংলিশ আন্ড বাংলা মিক্সড টাগেদার",
            t("I am speaking English and Bangla mixed together"),
        )
    }

    @Test fun contractionsAndPunctuationAreHandled() {
        assertEquals("ডিডেন্ট ইউ ফিক্স দিস?", t("Didn't you fix this?"))
        assertEquals("ইন 2026, ওকে!", t("in 2026, ok!"))
        assertEquals("আমি আমি, কেমন", EnglishBangla.transliterateLatinWords("আমি ami, kemon"))
    }

    @Test fun unknownWordsStillUseBanglaScript() {
        val converted = t("zzz")
        assertTrue(converted.isNotEmpty())
        assertTrue(converted.any { it in '\u0980'..'\u09FF' })
        assertFalse(converted.any { it in 'a'..'z' || it in 'A'..'Z' })
    }

    private fun findAsset(): File {
        var dir: File? = File(System.getProperty("user.dir")).absoluteFile
        while (dir != null) {
            val f = File(dir, "keyboard/app/src/main/assets/dict/en_bangla.tsv.gz")
            if (f.isFile) return f
            dir = dir.parentFile
        }
        error("en_bangla.tsv.gz not found above " + System.getProperty("user.dir"))
    }
}
