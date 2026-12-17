package com.humming.keyboard

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

/**
 * Developer vocabulary, compound spoken phrase fusion, and indexed Soundex + Damerau-Levenshtein
 * fuzzy matcher aligned with `core/src/vocab.rs`.
 */
private const val MIN_TERM_ALPHA_LEN = 4
private const val MIN_DEV_FUZZY_TERM_LEN = 7
private const val MIN_DEV_FUZZY_INPUT_LEN = 6
private const val MAX_FUZZY_THRESHOLD = 0.5f
private const val DEFAULT_FUZZY_THRESHOLD = 0.25f
private const val DEV_EDIT_RATIO = 0.25f
private const val DEV_MAX_RAW_SCORE = 0.30f
private const val SOUNDEX_BONUS = 0.55f
private const val DEV_SCORE_LIMIT = 0.22f
private const val SOUNDEX_LEN = 4
private const val BUILDER_PADDING = 16
private const val OSA_ROWS = 3
private const val MAX_DP_LEN = 256

private val SOUNDEX_DIGITS = mapOf(
    'B' to '1', 'F' to '1', 'P' to '1', 'V' to '1',
    'C' to '2', 'G' to '2', 'J' to '2', 'K' to '2', 'Q' to '2', 'S' to '2', 'X' to '2', 'Z' to '2',
    'D' to '3', 'T' to '3',
    'L' to '4',
    'M' to '5', 'N' to '5',
    'R' to '6',
)

private data class PhraseRule(
    val spokenParts: List<String>,
    val spokenKey: String,
    val written: String,
    val writtenLower: String,
)

private data class VocabCandidate(
    val index: Int,
    val written: String,
    val lower: String,
    val soundex: String,
    val fromUser: Boolean,
    val fuzzyEligible: Boolean,
)

private data class WsToken(val ws: String, val tok: String, val pre: String, val coreLower: String, val suf: String)

private fun matchesPhraseAt(tokens: List<WsToken>, start: Int, parts: List<String>): Boolean =
    start + parts.size <= tokens.size && parts.indices.all { j ->
        val tok = tokens[start + j]
        when {
            j == 0 && tok.suf.isNotEmpty() -> false
            j in 1 until (parts.size - 1) && (tok.pre.isNotEmpty() || tok.suf.isNotEmpty()) -> false
            j + 1 == parts.size && tok.pre.isNotEmpty() -> false
            else -> tok.coreLower == parts[j]
        }
    }

private fun computeMaxEdits(fromUser: Boolean, maxLen: Int, threshold: Float): Int =
    if (fromUser) ceil(maxLen * threshold).toInt() + 1 else maxOf(1, floor(maxLen * DEV_EDIT_RATIO).toInt())

private fun passesShapeAndGate(wordLower: String, cand: VocabCandidate, sameSdx: Boolean, maxEdits: Int): Boolean =
    abs(wordLower.length - cand.lower.length) <= maxEdits &&
        (cand.fromUser || sameSdx || wordLower[0] == cand.lower[0])

@Suppress("LongParameterList")
private fun acceptScore(
    dist: Int,
    maxLen: Int,
    maxEdits: Int,
    wordLower: String,
    cand: VocabCandidate,
    sameSdx: Boolean,
    threshold: Float,
): Float? {
    val pluralBlocked = !cand.fromUser && dist == 1 && wordLower.endsWith('s') && !cand.lower.endsWith('s')
    val rawScore = dist.toFloat() / maxLen.toFloat()
    val weighted = if (sameSdx) rawScore * SOUNDEX_BONUS else rawScore
    val limit = if (cand.fromUser) threshold else minOf(threshold, DEV_SCORE_LIMIT)
    val withinDevRaw = cand.fromUser || rawScore <= DEV_MAX_RAW_SCORE
    return weighted.takeIf { dist <= maxEdits && !pluralBlocked && withinDevRaw && weighted < limit }
}

private fun osaDistance(a: String, b: String, rows: Array<IntArray>): Int = when {
    a.isEmpty() -> b.length
    b.isEmpty() -> a.length
    else -> {
        val n = b.length
        val fits = n + 1 <= rows[0].size
        var prev2 = if (fits) rows[0] else IntArray(n + 1)
        var prev1 = if (fits) rows[1] else IntArray(n + 1)
        var curr = if (fits) rows[2] else IntArray(n + 1)
        for (j in 0..n) prev1[j] = j
        for (i in 1..a.length) {
            fillOsaRow(a, b, i, prev2, prev1, curr)
            val tmp = prev2
            prev2 = prev1
            prev1 = curr
            curr = tmp
        }
        prev1[n]
    }
}

@Suppress("LongParameterList")
private fun fillOsaRow(a: String, b: String, i: Int, prev2: IntArray, prev1: IntArray, curr: IntArray) {
    curr[0] = i
    for (j in 1..b.length) {
        val cost = if (a[i - 1] == b[j - 1]) 0 else 1
        var v = minOf(prev1[j] + 1, curr[j - 1] + 1, prev1[j - 1] + cost)
        val canSwap = i > 1 && j > 1
        if (canSwap && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) {
            v = minOf(v, prev2[j - 2] + 1)
        }
        curr[j] = v
    }
}

internal object DevVocab {

    private val rawPhraseRules: List<Pair<String, String>> = listOf(
        "visual studio code" to "VS Code",
        "sherpa o n n x" to "sherpa-onnx",
        "tailwind c s s" to "Tailwind CSS",
        "post gre s q l" to "PostgreSQL",
        "post res q l" to "PostgreSQL",
        "right-ahead logging" to "write-ahead logging",
        "right ahead logging" to "write-ahead logging",
        "rightite ahead logging" to "write-ahead logging",
        "git hub actions" to "GitHub Actions",
        "github actions" to "GitHub Actions",
        "sherpa on x" to "sherpa-onnx",
        "parakeet t d t" to "Parakeet TDT",
        "whisper c p p" to "whisper.cpp",
        "s u p a base" to "Supabase",
        "o auth two" to "OAuth2",
        "o auth 2" to "OAuth2",
        "fast a p i" to "FastAPI",
        "rest a p i" to "REST API",
        "chat g p t" to "ChatGPT",
        "web r t c" to "WebRTC",
        "web g p u" to "WebGPU",
        "g r p c" to "gRPC",
        "c i c d" to "CI/CD",
        "tailwind css" to "Tailwind CSS",
        "hugging face" to "Hugging Face",
        "web assembly" to "WebAssembly",
        "sherpa onnx" to "sherpa-onnx",
        "sherpa ang's" to "sherpa-onnx",
        "sherpa anx" to "sherpa-onnx",
        "sherput as" to "sherpa-onnx",
        "docker compompose" to "Docker Compose",
        "docker compose" to "Docker Compose",
        "barrow checker" to "borrow checker",
        "fatlink time" to "fat link time",
        "cube cuddle" to "kubectl",
        "kube cuddle" to "kubectl",
        "kube control" to "kubectl",
        "type script" to "TypeScript",
        "java script" to "JavaScript",
        "post gres" to "PostgreSQL",
        "post gress" to "PostgreSQL",
        "post resql" to "PostgreSQL",
        "my s q l" to "MySQL",
        "my sequel" to "MySQL",
        "s q lite" to "SQLite",
        "sequel lite" to "SQLite",
        "graph q l" to "GraphQL",
        "json rpc" to "JSON-RPC",
        "json l" to "JSONL",
        "tensor flow" to "TensorFlow",
        "pie torch" to "PyTorch",
        "p y torch" to "PyTorch",
        "open a i" to "OpenAI",
        "oauth 2" to "OAuth2",
        "o auth" to "OAuth",
        "web rtc" to "WebRTC",
        "web gpu" to "WebGPU",
        "web socket" to "WebSocket",
        "web sockets" to "WebSockets",
        "flloat sixteen" to "float16",
        "float sixteen" to "float16",
        "float 16" to "float16",
        "float 32" to "float32",
        "bfloat 16" to "bfloat16",
        "proto buff" to "Protobuf",
        "proto buf" to "Protobuf",
        "terra form" to "Terraform",
        "tail wind" to "Tailwind",
        "cloud flare" to "Cloudflare",
        "super base" to "Supabase",
        "git hub" to "GitHub",
        "git lab" to "GitLab",
        "bit bucket" to "Bitbucket",
        "next j s" to "Next.js",
        "node j s" to "Node.js",
        "p y o 3" to "PyO3",
        "pie o 3" to "PyO3",
        "m c p" to "MCP",
        "dev ops" to "DevOps",
        "sha 256" to "SHA256",
        "dot env" to ".env",
        "humming keyboard" to "Humming Keyboard",
    )

    private val phraseRules: List<PhraseRule> = rawPhraseRules.map { (spoken, written) ->
        PhraseRule(
            spokenParts = spoken.split(' '),
            spokenKey = spoken,
            written = written,
            writtenLower = written.lowercase(),
        )
    }

    private val devVocabPack: List<String> = listOf(
        "TypeScript", "JavaScript", "Python", "Kotlin", "Golang", "Cython", "WebAssembly", "Wasm", "Wasmtime",
        "Wasmer", "Node.js", "Deno", "rustc", "clippy", "rustfmt", "maturin", "PyO3", "PyPI", "pytest", "Gradle",
        "CMake", "Bazel", "Webpack", "Vite", "Vitest", "esbuild", "Rollup", "Turborepo", "Turbopack", "pnpm",
        "Tauri", "Next.js", "Svelte", "SvelteKit", "SolidJS", "HTMX", "Tailwind", "TailwindCSS", "FastAPI", "Django",
        "Axum", "Tokio", "Serde", "Jetpack", "FlorisBoard", "SwiftUI", "UIKit", "Ktor", "Zustand", "Prisma", "tRPC",
        "SQLAlchemy",
        "PyTorch", "TensorFlow", "TensorRT", "FlashAttention", "ONNX", "sherpa-onnx", "whisper.cpp", "Parakeet",
        "Moonshine", "LibriSpeech", "HuggingFace", "llama.cpp", "Ollama", "vLLM", "OpenAI", "Anthropic", "DeepSeek",
        "ChatGPT", "Mistral", "LangChain", "LangGraph", "Qdrant", "pgvector", "CUDA", "CoreML", "DirectML", "Vulkan",
        "NNAPI", "WebGPU", "WebGL", "WebRTC", "float16", "float32", "bfloat16", "GGUF", "Safetensors", "Deepgram",
        "LiveKit", "NumPy", "SciPy", "Polars",
        "Kubernetes", "kubectl", "Terraform", "Pulumi", "Docker", "Dockerfile", "Podman", "Cloudflare", "Vercel",
        "Supabase", "Postgres", "PostgreSQL", "SQLite", "MySQL", "DuckDB", "ClickHouse", "Redis", "Valkey", "Kafka",
        "RabbitMQ", "Prometheus", "Grafana", "OpenTelemetry", "Datadog", "PagerDuty", "Nginx", "Tailscale", "WireGuard",
        "GitHub", "GitLab", "Bitbucket", "Playwright", "gitleaks", "CodeQL", "Dependabot", "GraphQL", "gRPC",
        "Protobuf", "WebSocket", "OpenAPI", "JSONL", "YAML", "TOML", "OAuth", "OAuth2", "OIDC", "HMAC", "SHA-256",
        "Ed25519", "Minisign", "JSON-RPC", "dotenv", "localhost", "Asyncio", "Pydantic", "Uniffi", "Figma", "Twilio",
        "humming_core", "Humming",
    )

    private val ambiguousCommonEnglish: Set<String> = setOf(
        "about", "after", "again", "against", "almost", "along", "already", "also", "always",
        "among", "another", "answer", "around", "asked", "based", "because", "become", "before",
        "began", "begin", "being", "below", "between", "better", "beyond", "black", "board",
        "books", "bring", "brown", "build", "built", "called", "cannot", "carry", "cause",
        "change", "check", "child", "class", "clean", "clear", "close", "clouds", "color",
        "comes", "common", "container", "containers", "could", "course", "cover", "create", "doctor", "doing", "drawn",
        "drink", "drive", "early", "earth", "eight", "either", "enough", "enter", "every",
        "falls", "false", "family", "faster", "feels", "field", "first", "floor", "focus",
        "force", "forms", "found", "frame", "front", "fully", "funny", "given", "gives",
        "going", "good", "grand", "great", "green", "ground", "group", "grown", "hands",
        "happy", "heard", "heart", "heavy", "hello", "helps", "hence", "higher", "holds",
        "homes", "horse", "hours", "house", "human", "hundred", "ideas", "image", "index",
        "inner", "input", "inside", "instead", "issue", "items", "joint", "judge", "keeps",
        "kinds", "known", "knows", "large", "later", "laugh", "layer", "learn", "least",
        "leave", "legal", "level", "light", "liked", "likes", "linux", "lists", "little",
        "local", "locks", "logic", "longer", "looks", "lower", "maker", "makes", "match",
        "maybe", "means", "meant", "metal", "might", "miles", "model", "money", "month",
        "mostly", "mother", "moved", "moves", "music", "named", "names", "needs", "never",
        "newly", "night", "noise", "north", "noted", "notes", "novel", "number", "occur",
        "often", "older", "opened", "order", "other", "ought", "outer", "owner", "pages",
        "paper", "parts", "party", "passed", "paths", "pause", "peace", "pedantic", "people", "piece",
        "place", "plain", "plans", "plant", "plays", "point", "power", "press", "price",
        "print", "prior", "prize", "proof", "proud", "prove", "pulls", "pulse", "quick",
        "quiet", "quite", "quote", "radio", "raise", "range", "rapid", "ratio", "reach",
        "react", "reads", "ready", "really", "reason", "recent", "record", "render", "reply",
        "report", "result", "return", "right", "river", "roads", "rooms", "rough", "round",
        "route", "rules", "rusty", "sadly", "saved", "scale", "scene", "scope", "score",
        "seems", "sense", "serve", "seven", "shall", "shape", "share", "sharp", "sheet",
        "shelf", "shell", "shift", "shine", "ships", "shirt", "shock", "shoes", "short",
        "shown", "shows", "sides", "sight", "signs", "since", "sixth", "sixty", "sized",
        "sizes", "skill", "sleep", "slide", "small", "smart", "smile", "smith", "smoke",
        "solid", "solve", "sorry", "sound", "south", "space", "spare", "speak", "speed",
        "spend", "spent", "split", "spoke", "sport", "staff", "stage", "stand", "start",
        "state", "stays", "steam", "steel", "steps", "stick", "still", "stock", "stone",
        "stood", "stops", "store", "storm", "story", "strip", "stuck", "study", "stuff",
        "style", "sugar", "super", "sweet", "swift", "table", "taken", "takes", "talks",
        "tasks", "taste", "taxes", "teach", "teams", "tears", "tells", "terms", "tests",
        "thank", "their", "theme", "there", "these", "thick", "thing", "think", "third",
        "those", "three", "threw", "throw", "tight", "times", "tired", "title", "today",
        "token", "tools", "topic", "tory", "total", "touch", "tough", "tower", "track",
        "trade", "train", "treat", "trees", "trend", "trial", "tried", "tries", "truck",
        "truly", "trust", "truth", "twice", "types", "under", "union", "units", "until",
        "upper", "urban", "usage", "users", "using", "usual", "valid", "value", "video",
        "views", "visit", "vital", "voice", "votes", "wages", "waits", "walks", "walls",
        "wants", "waste", "watch", "water", "waves", "weeks", "weird", "where", "which",
        "while", "white", "whole", "whose", "wider", "wishes", "woman", "women", "words",
        "works", "world", "worry", "worse", "worst", "worth", "would", "wound", "write",
        "wrong", "wrote", "years", "yield", "young", "youth",
    )

    private val devExactByLower: Map<String, VocabCandidate>
    private val devFuzzyBySoundex: Map<String, List<VocabCandidate>>
    private val devFuzzyByFirstChar: Map<Char, List<VocabCandidate>>

    init {
        val exact = HashMap<String, VocabCandidate>(devVocabPack.size)
        val bySoundex = HashMap<String, MutableList<VocabCandidate>>()
        val byFirst = HashMap<Char, MutableList<VocabCandidate>>()
        var nextIndex = 0
        for (term in devVocabPack) {
            val lower = term.lowercase()
            val alphaLen = lower.count { it.isLetter() }
            val eligible = ' ' !in lower && alphaLen >= MIN_TERM_ALPHA_LEN && lower !in ambiguousCommonEnglish
            if (eligible && !exact.containsKey(lower)) {
                val cand = VocabCandidate(
                    index = nextIndex++,
                    written = term,
                    lower = lower,
                    soundex = soundexCode(lower),
                    fromUser = false,
                    fuzzyEligible = alphaLen >= MIN_DEV_FUZZY_TERM_LEN,
                )
                exact[lower] = cand
                if (cand.fuzzyEligible) {
                    if (cand.soundex.isNotEmpty()) {
                        bySoundex.getOrPut(cand.soundex) { ArrayList() }.add(cand)
                    }
                    byFirst.getOrPut(lower[0]) { ArrayList() }.add(cand)
                }
            }
        }
        devExactByLower = exact
        devFuzzyBySoundex = bySoundex
        devFuzzyByFirstChar = byFirst
    }

    fun clean(raw: String, userReplacements: List<Pair<String, String>> = emptyList()): String {
        val afterUser = TextCleanup.replacePhrases(raw, userReplacements)
        val excluded = HashSet<String>(userReplacements.size * 2)
        for ((spoken, written) in userReplacements) {
            val s = spoken.trim().lowercase()
            val w = written.trim().lowercase()
            if (s.isNotEmpty()) excluded.add(s)
            if (w.isNotEmpty()) excluded.add(w)
        }
        return applyVocab(afterUser, devPack = true, excludedLowercase = excluded)
    }

    fun applyVocab(
        text: String,
        userTerms: List<String> = emptyList(),
        devPack: Boolean = true,
        fuzzyThreshold: Float = DEFAULT_FUZZY_THRESHOLD,
        excludedLowercase: Set<String> = emptySet(),
    ): String {
        if (text.isBlank()) return text
        val afterPhrases = if (devPack) applyPhraseRules(text, excludedLowercase) else text
        val userExact = LinkedHashMap<String, VocabCandidate>()
        for (rawTerm in userTerms) {
            val w = rawTerm.trim()
            val lower = w.lowercase()
            val noBraces = '{' !in w && '}' !in w
            val eligible = w.isNotEmpty() && noBraces && w.none { it.isWhitespace() }
            if (eligible && lower.count { it.isLetter() } >= MIN_TERM_ALPHA_LEN && !userExact.containsKey(lower)) {
                userExact[lower] = VocabCandidate(
                    index = userExact.size,
                    written = w,
                    lower = lower,
                    soundex = soundexCode(lower),
                    fromUser = true,
                    fuzzyEligible = true,
                )
            }
        }
        val clamped = fuzzyThreshold.coerceIn(0f, MAX_FUZZY_THRESHOLD)
        val hasCandidates = userExact.isNotEmpty() || (devPack && devExactByLower.isNotEmpty())
        return if (!hasCandidates || clamped <= 0f) {
            afterPhrases
        } else {
            applyFuzzyWords(afterPhrases, userExact, devPack, clamped, excludedLowercase)
        }
    }

    fun soundexCode(word: String): String {
        val letters = word.filter { it in 'a'..'z' || it in 'A'..'Z' }
        if (letters.isEmpty()) return ""
        val out = CharArray(SOUNDEX_LEN) { '0' }
        out[0] = letters[0].uppercaseChar()
        var idx = 1
        var prev = SOUNDEX_DIGITS[out[0]] ?: '0'
        for (ch in letters.drop(1)) {
            if (idx >= SOUNDEX_LEN) break
            val upper = ch.uppercaseChar()
            val d = SOUNDEX_DIGITS[upper] ?: '0'
            if (d != '0' && d != prev) out[idx++] = d
            if (upper != 'H' && upper != 'W') prev = d
        }
        return String(out)
    }

    private fun tokenizeWithWs(text: String): List<WsToken> {
        val out = ArrayList<WsToken>()
        var pos = 0
        while (pos < text.length) {
            val wsStart = pos
            while (pos < text.length && text[pos].isWhitespace()) pos++
            val tokStart = pos
            while (pos < text.length && !text[pos].isWhitespace()) pos++
            val tok = text.substring(tokStart, pos)
            val start = tok.indexOfFirst { it.isLetterOrDigit() }
            val pre = if (start < 0) tok else tok.substring(0, start)
            val suf = if (start < 0) "" else tok.substring(tok.indexOfLast { it.isLetterOrDigit() } + 1)
            val coreEnd = (tok.length - suf.length).coerceAtLeast(pre.length)
            val core = tok.substring(pre.length, coreEnd).lowercase()
            out.add(WsToken(text.substring(wsStart, tokStart), tok, pre, core, suf))
        }
        return out
    }

    private fun applyPhraseRules(text: String, excluded: Set<String>): String {
        val tokens = tokenizeWithWs(text)
        if (tokens.isEmpty()) return text
        val out = StringBuilder(text.length + BUILDER_PADDING)
        var i = 0
        while (i < tokens.size) {
            val idx = i
            val match = phraseRules.firstOrNull { rule ->
                rule.spokenKey !in excluded &&
                    rule.writtenLower !in excluded &&
                    matchesPhraseAt(tokens, idx, rule.spokenParts)
            }
            if (match != null) {
                val endIdx = i + match.spokenParts.size - 1
                out.append(tokens[i].ws).append(tokens[i].pre).append(match.written).append(tokens[endIdx].suf)
                i += match.spokenParts.size
            } else {
                out.append(tokens[i].ws).append(tokens[i].tok)
                i++
            }
        }
        return out.toString()
    }

    private fun applyFuzzyWords(
        text: String,
        userExact: Map<String, VocabCandidate>,
        devPack: Boolean,
        threshold: Float,
        excluded: Set<String>,
    ): String {
        val tokens = tokenizeWithWs(text)
        val out = StringBuilder(text.length + BUILDER_PADDING)
        val rows = Array(OSA_ROWS) { IntArray(MAX_DP_LEN) }
        for (t in tokens) {
            out.append(t.ws)
            val lower = t.coreLower
            val alphaCount = lower.count { it.isLetter() }
            val skip = alphaCount < MIN_TERM_ALPHA_LEN || lower in ambiguousCommonEnglish
            val exact = if (!skip) {
                userExact[lower] ?: devExactByLower[lower]?.takeIf {
                    devPack && it.lower !in excluded && !userExact.containsKey(it.lower)
                }
            } else {
                null
            }
            val replaced = when {
                skip -> null
                exact != null -> exact.written
                else -> bestFuzzyMatch(lower, alphaCount, userExact, devPack, threshold, excluded, rows)
            }
            if (replaced != null) {
                out.append(t.pre).append(replaced).append(t.suf)
            } else {
                out.append(t.tok)
            }
        }
        return out.toString()
    }

    @Suppress("LongParameterList")
    private fun bestFuzzyMatch(
        lower: String,
        alphaCount: Int,
        userExact: Map<String, VocabCandidate>,
        devPack: Boolean,
        threshold: Float,
        excluded: Set<String>,
        rows: Array<IntArray>,
    ): String? {
        val wordSoundex = soundexCode(lower)
        val candidates = ArrayList<VocabCandidate>(userExact.size + BUILDER_PADDING)
        candidates.addAll(userExact.values)
        if (devPack && alphaCount >= MIN_DEV_FUZZY_INPUT_LEN) {
            collectDevCandidates(lower, wordSoundex, userExact, excluded, candidates)
        }
        var best: String? = null
        var bestScore = Float.MAX_VALUE
        var bestOrder = Int.MAX_VALUE
        for (cand in candidates) {
            val score = scoreCandidate(lower, wordSoundex, cand, threshold, rows)
            val better = score != null && (score < bestScore || (score == bestScore && cand.index < bestOrder))
            if (better) {
                bestScore = score!!
                bestOrder = cand.index
                best = cand.written
            }
        }
        return best
    }

    private fun collectDevCandidates(
        lower: String,
        wordSoundex: String,
        userExact: Map<String, VocabCandidate>,
        excluded: Set<String>,
        out: MutableList<VocabCandidate>,
    ) {
        val seenIds = HashSet<Int>()
        val buckets = listOfNotNull(
            wordSoundex.takeIf { it.isNotEmpty() }?.let { devFuzzyBySoundex[it] },
            lower.firstOrNull()?.let { devFuzzyByFirstChar[it] },
        )
        for (bucket in buckets) {
            bucket.filterTo(out) { cand ->
                cand.lower !in excluded && !userExact.containsKey(cand.lower) && seenIds.add(cand.index)
            }
        }
    }

    private fun scoreCandidate(
        wordLower: String,
        wordSoundex: String,
        cand: VocabCandidate,
        threshold: Float,
        rows: Array<IntArray>,
    ): Float? {
        val maxLen = maxOf(wordLower.length, cand.lower.length)
        val maxEdits = computeMaxEdits(cand.fromUser, maxLen, threshold)
        val sameSdx = wordSoundex.isNotEmpty() && wordSoundex == cand.soundex
        val ready = maxLen > 0 && cand.fuzzyEligible && passesShapeAndGate(wordLower, cand, sameSdx, maxEdits)
        return if (ready) {
            acceptScore(osaDistance(wordLower, cand.lower, rows), maxLen, maxEdits, wordLower, cand, sameSdx, threshold)
        } else {
            null
        }
    }
}
