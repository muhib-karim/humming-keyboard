package com.humming.keyboard

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DevVocabTest {
    private fun findVectorsFile(name: String): File {
        var dir: File? = File(System.getProperty("user.dir")).absoluteFile
        while (dir != null) {
            val f = File(dir, "core/testdata/$name")
            if (f.isFile) return f
            dir = dir.parentFile
        }
        error("core/testdata/$name not found above " + System.getProperty("user.dir"))
    }

    private fun JsonObject.firstString(vararg keys: String): String? =
        keys.firstNotNullOfOrNull { get(it)?.jsonPrimitive?.contentOrNull }

    private fun JsonObject.firstStringList(vararg keys: String): List<String> =
        keys.firstNotNullOfOrNull { get(it)?.jsonArray }
            ?.map { it.jsonPrimitive.content }
            ?: emptyList()

    @Test
    fun sharedVectors() {
        val file = findVectorsFile("dev_vocab_vectors.json")
        val parsed = Json.parseToJsonElement(file.readText().trim())
        val array: JsonArray = when (parsed) {
            is JsonArray -> parsed
            else -> parsed.jsonObject.let { obj ->
                (obj["vectors"] ?: obj["cases"])?.jsonArray ?: error("Unexpected dev_vocab_vectors.json shape")
            }
        }
        assertTrue("need real dev_vocab vectors", array.isNotEmpty())
        for ((i, el) in array.withIndex()) {
            val v = el.jsonObject
            val input = v.firstString("input", "text", "raw")!!
            val expect = v.firstString("expect", "expected", "output")!!
            val userTerms = v.firstStringList("custom", "user_entries", "userTerms", "dictionary")
            val devPack = (v["dev_pack"] ?: v["devPack"])?.jsonPrimitive?.booleanOrNull ?: true
            val threshold = (v["fuzzy_threshold"] ?: v["fuzzyThreshold"])?.jsonPrimitive?.floatOrNull
                ?: DEFAULT_FUZZY_THRESHOLD
            val excluded = v.firstStringList("excluded", "excluded_lowercase").map { it.lowercase() }.toSet()
            val got = DevVocab.applyVocab(input, userTerms, devPack, threshold, excluded)
            assertEquals("dev_vocab vector #$i ($input)", expect, got)
        }
    }

    @Test
    fun sharedSnippetVectors() {
        val file = findVectorsFile("snippet_vectors.json")
        val array = Json.parseToJsonElement(file.readText().trim()).jsonArray
        assertTrue("need real snippet vectors", array.isNotEmpty())
        for ((i, el) in array.withIndex()) {
            val v = el.jsonObject
            val input = v["input"]!!.jsonPrimitive.content
            val date = v["date"]!!.jsonPrimitive.content
            val time = v["time"]!!.jsonPrimitive.content
            val clipboard = v["clipboard"]?.jsonPrimitive?.contentOrNull
            val expect = v["expected"]!!.jsonPrimitive.content
            assertEquals(
                "snippet vector #$i ($input)",
                expect,
                TextCleanup.expandSnippets(input, date, time, clipboard),
            )
        }
    }

    @Test
    fun soundexHandlesEmptyUnicodeAndPhonetics() {
        assertEquals("", DevVocab.soundexCode(""))
        assertEquals("", DevVocab.soundexCode("\uD83D\uDE00"))
        assertEquals(DevVocab.soundexCode("Kubernetes"), DevVocab.soundexCode("Kuberneties"))
        assertEquals(DevVocab.soundexCode("TypeScript"), DevVocab.soundexCode("Typescrypt"))
    }

    @Test
    fun phraseFusionHandlesCompoundDevSpeech() {
        val out = DevVocab.applyVocab(
            "push git hub changes via cube cuddle to post gres and open a i",
            fuzzyThreshold = DEFAULT_FUZZY_THRESHOLD,
        )
        assertEquals("push GitHub changes via kubectl to PostgreSQL and OpenAI", out)
    }

    @Test
    fun fuzzyVocabFixesMisheardTermsAndPreservesPunctuation() {
        val out = DevVocab.applyVocab(
            "Using (kuberneties) and anthropik!",
            userTerms = listOf("Anthropic"),
            fuzzyThreshold = DEFAULT_FUZZY_THRESHOLD,
        )
        assertEquals("Using (Kubernetes) and Anthropic!", out)
    }

    @Test
    fun commonEnglishProseAndPluralsStayUntouched() {
        val prose = "The doctor said the four rustic houses held swift flasks and transformed metal cargo."
        assertEquals(prose, DevVocab.applyVocab(prose))
        val line = "Launch the containers using Docker Compose and inspect the health check."
        assertEquals(line, DevVocab.applyVocab(line))
        assertEquals(
            "Authenticate using an OAuth2 bearer token",
            DevVocab.applyVocab("Authenticate using an OAuth 2 bearer token"),
        )
    }

    @Test
    fun multibyteEmojiAndCjkPunctuationNeverCrash() {
        val out = DevVocab.applyVocab("\u300Chuming\u300D\uD83D\uDE00", userTerms = listOf("Humming"))
        assertEquals("\u300CHumming\u300D\uD83D\uDE00", out)
        assertNotEquals("", DevVocab.soundexCode("Humming"))
    }

    @Test
    fun userReplacementsExcludeConflictingBuiltinRules() {
        val out = DevVocab.clean("run cube cuddle now", listOf("cube cuddle" to "customctl"))
        assertEquals("run customctl now", out)
    }

    @Test
    fun snippetExpansionSupportsDeterministicDateAndTime() {
        assertEquals(
            "Meeting 2026-12-17 14:05 notes.",
            TextCleanup.expandSnippets("Meeting {date} {time} notes.", date = "2026-12-17", time = "14:05"),
        )
        val fromPhrase = TextCleanup.replacePhrases("my stamp", listOf("my stamp" to "{date} {time}"))
        assertTrue(Regex("""\d{4}-\d{2}-\d{2} \d{2}:\d{2}""").matches(fromPhrase))
    }

    private companion object {
        const val DEFAULT_FUZZY_THRESHOLD = 0.25f
    }
}
