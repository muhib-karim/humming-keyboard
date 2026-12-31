/*
 * Humming (added file, Apache-2.0 like the rest of this fork).
 *
 * English words -> phonetic Bangla script for dictation on a Bangla keyboard. The pronunciation
 * dictionary (assets/dict/en_bangla.tsv.gz) is a 25k-word CMUdict subset; common irregular words
 * are overridden below; other words fall back to the Avro-style [BanglaPhonetic] transliterator.
 */
package com.humming.keyboard

import android.content.Context
import android.util.Log
import java.util.Locale
import java.util.zip.GZIPInputStream

@Suppress("TooManyFunctions") // One cohesive pronunciation table and asset loader.
object EnglishBangla {
    private const val TAG = "HUMMING"
    private const val ASSET = "dict/en_bangla.tsv.gz"
    private const val HASANTA = "\u09CD"
    private val WORD = Regex("[A-Za-z']+")

    private val vowels = setOf(
        "AA", "AE", "AH", "AO", "AW", "AY", "EH", "ER", "EY", "IH", "IY", "OW", "OY", "UH", "UW",
    )
    private val consonantKeys = setOf(
        "B", "CH", "D", "DH", "F", "G", "HH", "JH", "K", "L", "M", "N", "NG", "P", "R", "S", "SH",
        "T", "TH", "V", "W", "Y", "Z", "ZH",
    )
    private val vowelForms = mapOf(
        "AA" to ("আ" to "া"),
        "AE" to ("অ্যা" to "্যা"),
        "AW" to ("আউ" to "াউ"),
        "AY" to ("আই" to "াই"),
        "EH" to ("এ" to "ে"),
        "ER" to ("আর" to "ার"),
        "EY" to ("এ" to "ে"),
        "IH" to ("ই" to "ি"),
        "IY" to ("ই" to "ি"),
        "OW" to ("ও" to "ো"),
        "UH" to ("উ" to "ু"),
        "UW" to ("উ" to "ু"),
    )
    private val consonants = mapOf(
        "B" to "ব", "CH" to "চ", "D" to "ড", "DH" to "দ", "F" to "ফ", "G" to "গ", "HH" to "হ",
        "JH" to "জ", "K" to "ক", "L" to "ল", "M" to "ম", "N" to "ন", "P" to "প", "R" to "র",
        "S" to "স", "SH" to "শ", "T" to "ট", "TH" to "থ", "V" to "ভ", "Z" to "জ", "ZH" to "জ",
    )
    private val overrides = mapOf(
        "the" to "দ্য", "a" to "আ", "an" to "অ্যান", "of" to "অব", "on" to "অন",
        "you" to "ইউ", "your" to "ইয়োর", "we" to "উই", "will" to "উইল", "with" to "উইথ",
        "which" to "উইচ", "would" to "উড", "there" to "দেয়ার", "their" to "দেয়ার",
        "they" to "দে", "here" to "হিয়ার", "where" to "ওয়েয়ার", "four" to "ফোর",
        "for" to "ফর", "or" to "অর", "more" to "মোর", "door" to "ডোর", "before" to "বিফোর",
        "saw" to "সো", "law" to "লো", "draw" to "ড্রো", "idea" to "আইডিয়া", "area" to "এরিয়া",
        "english" to "ইংলিশ", "bangla" to "বাংলা", "bangladesh" to "বাংলাদেশ", "bengali" to "বেঙ্গলি",
        "phonetic" to "ফোনেটিক", "keyboard" to "কিবোর্ড", "phone" to "ফোন", "computer" to "কম্পিউটার",
        "mobile" to "মোবাইল", "water" to "ওয়াটার", "father" to "ফাদার", "mother" to "মাদার",
        "brother" to "ব্রাদার", "other" to "আদার", "another" to "আনাদার", "people" to "পিপল",
        "seven" to "সেভেন", "eleven" to "এলেভেন", "hundred" to "হান্ড্রেড", "twenty" to "টুয়েন্টি",
        "because" to "বিকজ", "what" to "ওয়াট", "one" to "ওয়ান", "once" to "ওয়ান্স", "two" to "টু",
        "three" to "থ্রি", "five" to "ফাইভ", "six" to "সিক্স", "eight" to "এইট", "nine" to "নাইন",
        "ten" to "টেন", "without" to "উইদাউট", "something" to "সামথিং", "nothing" to "নাথিং",
        "everything" to "এভরিথিং", "anything" to "এনিথিং", "understand" to "আন্ডারস্ট্যান্ড",
        "understood" to "আন্ডারস্টুড", "output" to "আউটপুট", "input" to "ইনপুট", "speaking" to "স্পিকিং",
        "speak" to "স্পিক", "speech" to "স্পিচ", "dictation" to "ডিক্টেশন", "automatically" to "অটোমেটিক্যালি",
        "activate" to "অ্যাক্টিভেট", "download" to "ডাউনলোড", "update" to "আপডেট", "mixed" to "মিক্সড",
        "mix" to "মিক্স", "does" to "ডাজ", "do" to "ডু", "hello" to "হ্যালো", "equal" to "ইকুয়াল",
        "today" to "টুডে", "tomorrow" to "টুমরো", "tonight" to "টুনাইট", "between" to "বিটুইন",
        "sentence" to "সেন্টেন্স", "transliteration" to "ট্রান্সলিটারেশন", "transliterate" to "ট্রান্সলিটারেট",
        "completely" to "কমপ্লিটলি", "question" to "কোয়েসচন", "quiet" to "কুয়াইট", "quite" to "কোয়াইট",
        "quick" to "কুইক", "quickly" to "কুইক্লি", "queen" to "কুইন", "square" to "স্কোয়ার",
        "only" to "অনলি", "also" to "অলসো", "always" to "অলওয়েজ", "almost" to "অলমোস্ট",
        "minute" to "মিনিট", "hour" to "আওয়ার", "woman" to "ওম্যান", "women" to "উইমেন",
        "country" to "কান্ট্রি", "language" to "ল্যাঙ্গুয়েজ", "languages" to "ল্যাঙ্গুয়েজেস",
        "little" to "লিটল", "middle" to "মিডল", "title" to "টাইটেল", "table" to "টেবিল",
        "apple" to "অ্যাপল", "example" to "এক্সাম্পল", "simple" to "সিমপল", "possible" to "পসিবল",
        "different" to "ডিফারেন্ট", "important" to "ইমপর্ট্যান্ট", "information" to "ইনফরমেশন",
        "education" to "এডুকেশন", "year" to "ইয়ার", "beyond" to "বিয়ন্ড", "use" to "ইউজ",
        "google" to "গুগল", "facebook" to "ফেসবুক", "whatsapp" to "ওয়াটসঅ্যাপ",
        "instagram" to "ইনস্টাগ্রাম", "youtube" to "ইউটিউব", "android" to "অ্যান্ড্রয়েড",
        "can't" to "ক্যান্ট", "won't" to "ওন্ট", "don't" to "ডোন্ট", "doesn't" to "ডাজেন্ট",
        "didn't" to "ডিডেন্ট", "isn't" to "ইজেন্ট", "aren't" to "আরেন্ট", "wasn't" to "ওয়াজেন্ট",
        "weren't" to "ওয়ারেন্ট", "couldn't" to "কুডেন্ট", "wouldn't" to "উডেন্ট",
        "shouldn't" to "শুডেন্ট", "haven't" to "হ্যাভেন্ট", "hasn't" to "হ্যাজেন্ট",
        "hadn't" to "হ্যাডেন্ট", "i'm" to "আম", "i've" to "আইভ", "i'll" to "আইল", "i'd" to "আইড",
        "you're" to "ইউর", "you've" to "ইউভ", "you'll" to "ইউল", "you'd" to "ইউড",
        "we're" to "উইর", "we've" to "উইভ", "we'll" to "উইল", "we'd" to "উইড",
        "they're" to "দেয়ার", "they've" to "দেইভ", "they'll" to "দেইল", "they'd" to "দেইড",
        "he's" to "হিজ", "she's" to "শিজ", "it's" to "ইটস", "that's" to "দ্যাটস",
        "there's" to "দেয়ারস", "what's" to "ওয়াটস", "let's" to "লেটস",
    )

    @Volatile private var cached: Map<String, String>? = null

    fun load(ctx: Context): Map<String, String> {
        cached?.let { return it }
        return synchronized(this) {
            cached ?: runCatching {
                ctx.applicationContext.assets.open(ASSET).use { input ->
                    GZIPInputStream(input).bufferedReader(Charsets.UTF_8).useLines { parseDictionary(it) }
                }
            }.getOrElse {
                Log.w(TAG, "English-Bangla pronunciation asset unavailable: ${it.message}")
                emptyMap()
            }.also { cached = it }
        }
    }

    internal fun parseDictionary(lines: Sequence<String>): Map<String, String> {
        val map = HashMap<String, String>()
        for (line in lines) {
            val tab = line.indexOf('\t')
            if (tab > 0) map[line.substring(0, tab)] = line.substring(tab + 1)
        }
        return map
    }

    /** All Latin-script words in [text] become phonetic Bangla when the active keyboard is Bangla. */
    fun forKeyboard(ctx: Context, text: String): String =
        if (ctx.keyboardLanguage() == "bn" && Prefs.banglaScript(ctx)) {
            transliterateLatinWords(text, load(ctx))
        } else {
            text
        }

    /**
     * Transliterates the Latin-script words of [text] to phonetic Bangla, leaving Bangla, digits and
     * punctuation as they are. [dictionary] maps lowercase English words to space-separated ARPAbet
     * phonemes; when omitted the known-word overrides and fallback rules still apply.
     */
    fun transliterateLatinWords(text: String, dictionary: Map<String, String> = emptyMap()): String =
        WORD.replace(text) { transliterateWord(it.value, dictionary) }

    private fun transliterateWord(word: String, dictionary: Map<String, String>): String {
        val lower = word.lowercase(Locale.ROOT)
        known(lower, dictionary)?.let { return it }
        val possessive = lower.endsWith("'s")
        val bare = if (possessive) lower.removeSuffix("'s") else lower.replace("'", "")
        val stem = known(bare, dictionary) ?: BanglaPhonetic.transliterate(bare)
        return stem + if (possessive) "স" else ""
    }

    private fun known(word: String, dictionary: Map<String, String>): String? =
        overrides[word] ?: dictionary[word]?.let { phonemesToBangla(it.split(' ')) }

    private data class Special(val text: String, val prev: String, val consumed: Int)

    private fun phonemesToBangla(phonemes: List<String>): String {
        val ph = phonemes.map { p -> p.trimEnd { c -> c in '0'..'2' } }.filter { it.isNotEmpty() }
        val out = StringBuilder()
        var prev: String? = null
        var prevConsonantLetter = false
        var i = 0
        while (i < ph.size) {
            val p = ph[i]
            val next = ph.getOrNull(i + 1)
            val special = specialPhonemes(p, next, prev, i + 2 == ph.size)
            when {
                special != null -> {
                    out.append(special.text)
                    prev = special.prev
                    prevConsonantLetter = false
                    i += special.consumed
                }
                p in vowels -> {
                    val pair = vowel(p, prev, next, i == ph.size - 1)
                    out.append(if (startsIndependent(prev)) pair.first else pair.second)
                    prev = p
                    prevConsonantLetter = false
                    i++
                }
                else -> {
                    prevConsonantLetter = appendConsonant(out, p, prev, next, prevConsonantLetter)
                    prev = p
                    i++
                }
            }
        }
        return out.toString()
    }

    private fun specialPhonemes(p: String, next: String?, prev: String?, final: Boolean): Special? = when {
        p == "Y" && next == "UW" -> Special(yodWithU(prev), "UW", 2)
        p == "IY" && next == "AH" && final -> Special(iya(prev), "AH", 2)
        else -> null
    }

    private fun yodWithU(prev: String?): String = when {
        prev == null -> "ইউ"
        isConsonant(prev) -> "িউ"
        else -> "ইউ"
    }

    private fun iya(prev: String?): String = if (startsIndependent(prev)) "ইয়া" else "িয়া"

    private fun appendConsonant(
        out: StringBuilder,
        p: String,
        prev: String?,
        next: String?,
        prevConsonantLetter: Boolean,
    ): Boolean {
        val glide = glideBangla(p, prev)
        return when {
            glide != null -> {
                out.append(glide)
                true
            }
            p == "NG" && (next == null || isConsonant(next)) -> {
                out.append("ং")
                false
            }
            else -> {
                if (prevConsonantLetter) out.append(HASANTA)
                out.append(if (p == "NG") "ঙ" else consonants[p] ?: p)
                true
            }
        }
    }

    private fun glideBangla(p: String, prev: String?): String? = when (p) {
        "Y" -> when {
            prev == null -> "ইয়"
            isVowel(prev) -> "য়"
            else -> "িয়"
        }
        "W" -> if (isConsonant(prev) && (prev == "K" || prev == "G")) "োয়" else "ওয়"
        else -> null
    }

    private fun vowel(p: String, prev: String?, next: String?, final: Boolean): Pair<String, String> = when (p) {
        "AH" -> if (next == "L" && final) "" to "" else "আ" to "া"
        "AO" -> when {
            final -> "ও" to "ো"
            prev == "W" -> "অ" to "া"
            else -> "অ" to ""
        }
        "OY" -> if (final) "অয়" to "য়" else "অয়ে" to "য়ে"
        else -> vowelForms[p] ?: (p to "")
    }

    private fun startsIndependent(prev: String?): Boolean = prev == null || isVowel(prev)
    private fun isVowel(v: String?): Boolean = v != null && v in vowels
    private fun isConsonant(v: String?): Boolean = v != null && v in consonantKeys
}
