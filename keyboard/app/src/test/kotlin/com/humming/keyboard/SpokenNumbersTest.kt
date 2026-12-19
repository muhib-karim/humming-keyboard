/*
 * Humming (added file, Apache-2.0 like the rest of this fork).
 */
package com.humming.keyboard

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SpokenNumbersTest {
    private data class Vector(val input: String, val expected: String, val protectedTerms: List<String>)

    private fun loadVectors(): List<Vector> {
        val candidates = listOf(
            File("../../core/testdata/spoken_numbers_vectors.json"),
            File("../core/testdata/spoken_numbers_vectors.json"),
            File("core/testdata/spoken_numbers_vectors.json"),
        )
        val file = candidates.firstOrNull { it.isFile } ?: error("spoken_numbers_vectors.json not found")
        val array = Json.parseToJsonElement(file.readText()).jsonArray
        return array.map { el ->
            val obj = el.jsonObject
            Vector(
                input = obj.getValue("input").jsonPrimitive.content,
                expected = obj.getValue("expected").jsonPrimitive.content,
                protectedTerms = obj["protected_terms"]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty(),
            )
        }
    }

    @Test
    fun matchesAllCanonicalVectors() {
        val vectors = loadVectors()
        assertTrue("expected canonical vectors", vectors.size >= 40)
        val failures = mutableListOf<String>()
        for (v in vectors) {
            val actual = SpokenNumbers.apply(v.input, protectedTerms = v.protectedTerms)
            if (actual != v.expected) {
                failures.add("input='${v.input}' expected='${v.expected}' actual='$actual'")
            }
        }
        assertEquals("mismatched spoken number vectors", emptyList<String>(), failures)
    }

    @Test
    fun integratesWithTextCleanup() {
        assertEquals("Meet at 7:15pm.", TextCleanup.apply("meet at seven fifteen pm"))
        assertEquals("Costs $15.40.", TextCleanup.apply("costs fifteen dollars and forty cents"))
        assertEquals("Open Five Guys.", TextCleanup.apply("open five guys", dictionary = listOf("Five Guys")))
    }
}
