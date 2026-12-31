package com.humming.keyboard

/** Avro-style Bangla phonetic transliteration (BanglaPhoneticTest). */
object BanglaPhonetic {
    private const val HASANTA = "্"
    private const val CAPITALS = "OIUTDNRS"
    private const val VOWEL_LETTERS = "aeiouAEIOU"
    private const val MAX_KEY = 3
    private val consonants: Map<String, String> by lazy {
        """
        kkh=ক্ষ|kh=খ|k=ক|q=ক|x=ক্স|gg=জ্ঞ|gh=ঘ|g=গ|Ng=ঙ|NG=ঞ|chh=ছ|ch=চ|c=চ|jh=ঝ|j=জ|
        Th=ঠ|T=ট|Dh=ঢ|D=ড|N=ণ|th=থ|t=ত|dh=ধ|d=দ|n=ন|ph=ফ|f=ফ|p=প|bh=ভ|v=ভ|b=ব|m=ম|
        z=য|r=র|l=ল|Rh=ঢ়|R=ড়|Sh=ষ|sh=শ|S=শ|s=স|h=হ
        """.trimIndent().replace("\n", "").split('|').associate { e ->
            e.indexOf('=').let { e.substring(0, it) to e.substring(it + 1) }
        }
    }
    private val vowels: Map<String, Pair<String, String>> by lazy {
        "rri=ঋ:ৃ|OI=ঐ:ৈ|OU=ঔ:ৌ|oo=উ:ু|ee=ঈ:ী|a=আ:া|i=ই:ি|I=ঈ:ী|u=উ:ু|U=ঊ:ূ|e=এ:ে|O=ও:ো|o=অ:"
            .split('|')
            .associate { e ->
                val eq = e.indexOf('=')
                val col = e.indexOf(':', eq + 1)
                e.substring(0, eq) to (e.substring(eq + 1, col) to e.substring(col + 1))
            }
    }
    fun isPhoneticInput(word: String): Boolean = word.isNotEmpty() && word.all { it in 'a'..'z' || it in 'A'..'Z' }
    private fun keepUpperCase(input: String, index: Int, ch: Char): Boolean =
        ch !in 'A'..'Z' || ch in CAPITALS || (ch == 'G' && index > 0 && input[index - 1] == 'N')
    private fun normalize(input: String): String {
        if (input.indices.all { keepUpperCase(input, it, input[it]) }) return input
        return buildString(input.length) {
            for (i in input.indices) {
                val c = input[i]
                append(if (keepUpperCase(input, i, c)) c else c.lowercaseChar())
            }
        }
    }
    private class State(val s: String) {
        val out = StringBuilder(s.length * 2)
        var afterConsonant = false
        var joinable = false
        var wordStart = true
        var i = 0
        fun resetWord(atStart: Boolean, len: Int = 1) {
            afterConsonant = false
            joinable = false
            wordStart = atStart
            i += len
        }
        fun step() {
            val c = s[i]
            when {
                c in '0'..'9' -> {
                    out.append('০' + (c - '0'))
                    resetWord(true)
                }
                c !in 'a'..'z' && c !in 'A'..'Z' -> {
                    out.append(c)
                    resetWord(true)
                }
                wordStart && i + 1 < s.length && c == 'o' && (s[i + 1] == 'i' || s[i + 1] == 'u') -> {
                    out.append(if (s[i + 1] == 'i') "ঐ" else "ঔ")
                    resetWord(false, 2)
                }
                s.startsWith("ng", i) -> stepNg()
                c == 'y' || c == 'w' -> stepGlide(c)
                else -> stepTable(c)
            }
        }
        private fun stepNg() {
            if (s.getOrNull(i + 2)?.let { it in VOWEL_LETTERS } == true) {
                if (joinable) out.append(HASANTA)
                out.append("ঙ")
                afterConsonant = true
                joinable = true
            } else {
                out.append("ং")
                afterConsonant = false
                joinable = false
            }
            wordStart = false
            i += 2
        }
        private fun stepGlide(c: Char) {
            if (joinable) {
                out.append(HASANTA).append(if (c == 'y') "য" else "ব")
                afterConsonant = true
            } else if (c == 'y') {
                out.append("য়")
                afterConsonant = true
            } else if (s.getOrNull(i + 1)?.let { it in VOWEL_LETTERS } == true) {
                out.append("ওয়")
                afterConsonant = true
            } else {
                out.append("ও")
                afterConsonant = false
            }
            joinable = false
            wordStart = false
            i++
        }
        private fun stepTable(c: Char) {
            for (len in minOf(MAX_KEY, s.length - i) downTo 1) {
                val key = s.substring(i, i + len)
                val v = vowels[key]
                val k = consonants[key]
                if (v != null) {
                    out.append(if (afterConsonant) v.second else v.first)
                    return resetWord(false, len)
                } else if (k != null) {
                    if (joinable) out.append(HASANTA)
                    out.append(k)
                    afterConsonant = true
                    joinable = true
                    wordStart = false
                    i += len
                    return
                }
            }
            out.append(c)
            resetWord(false)
        }
    }
    fun transliterate(latin: String): String = State(normalize(latin)).apply {
        while (i < s.length) step()
    }.out.toString()

    private val LATIN_WORD = Regex("[A-Za-z]+")

    /**
     * Transliterates the Latin-script words of [text] to phonetic Bangla, leaving Bangla, digits and punctuation as
     * they are. Used for dictation on a Bangla keyboard: an English word spoken there is written in Bangla letters.
     */
    fun transliterateLatinWords(text: String): String = LATIN_WORD.replace(text) { transliterate(it.value) }
}
