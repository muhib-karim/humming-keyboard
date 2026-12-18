package com.humming.keyboard

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

/** Developer vocab, compound spoken phrase fusion, and Soundex + OSA fuzzy matcher. */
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
private const val BUILDER_PAD = 16
private const val OSA_ROWS = 3
private const val MAX_DP_LEN = 256
private const val CASE_DELTA = 'a'.code - 'A'.code
private const val SOUNDEX_TABLE = "01230120022455012623010202"
private val RAW_PHRASES = """
    visual studio code=VS Code|sherpa o n n x=sherpa-onnx|tailwind c s s=Tailwind CSS|post gre s q l=PostgreSQL|
    post res q l=PostgreSQL|right-ahead logging=write-ahead logging|right ahead logging=write-ahead logging|
    rightite ahead logging=write-ahead logging|git hub actions=GitHub Actions|github actions=GitHub Actions|
    sherpa on x=sherpa-onnx|parakeet t d t=Parakeet TDT|whisper c p p=whisper.cpp|s u p a base=Supabase|
    o auth two=OAuth2|o auth 2=OAuth2|fast a p i=FastAPI|rest a p i=REST API|chat g p t=ChatGPT|web r t c=WebRTC|
    web g p u=WebGPU|g r p c=gRPC|c i c d=CI/CD|tailwind css=Tailwind CSS|hugging face=Hugging Face|
    web assembly=WebAssembly|sherpa onnx=sherpa-onnx|sherpa ang's=sherpa-onnx|sherpa anx=sherpa-onnx|
    sherput as=sherpa-onnx|docker compompose=Docker Compose|docker compose=Docker Compose|
    barrow checker=borrow checker|fatlink time=fat link time|cube cuddle=kubectl|kube cuddle=kubectl|
    kube control=kubectl|type script=TypeScript|java script=JavaScript|post gres=PostgreSQL|post gress=PostgreSQL|
    post resql=PostgreSQL|my s q l=MySQL|my sequel=MySQL|s q lite=SQLite|sequel lite=SQLite|graph q l=GraphQL|
    json rpc=JSON-RPC|json l=JSONL|tensor flow=TensorFlow|pie torch=PyTorch|p y torch=PyTorch|open a i=OpenAI|
    oauth 2=OAuth2|o auth=OAuth|web rtc=WebRTC|web gpu=WebGPU|web socket=WebSocket|web sockets=WebSockets|
    flloat sixteen=float16|float sixteen=float16|float 16=float16|float 32=float32|bfloat 16=bfloat16|
    proto buff=Protobuf|proto buf=Protobuf|terra form=Terraform|tail wind=Tailwind|cloud flare=Cloudflare|
    super base=Supabase|git hub=GitHub|git lab=GitLab|bit bucket=Bitbucket|next j s=Next.js|node j s=Node.js|
    p y o 3=PyO3|pie o 3=PyO3|m c p=MCP|dev ops=DevOps|sha 256=SHA256|dot env=.env|
    humming keyboard=Humming Keyboard
""".trimIndent()
private val RAW_TERMS = """
    TypeScript JavaScript Python Kotlin Golang Cython WebAssembly Wasm Wasmtime Wasmer Node.js Deno rustc clippy
    rustfmt maturin PyO3 PyPI pytest Gradle CMake Bazel Webpack Vite Vitest esbuild Rollup Turborepo Turbopack pnpm
    Tauri Next.js Svelte SvelteKit SolidJS HTMX Tailwind TailwindCSS FastAPI Django Axum Tokio Serde Jetpack
    FlorisBoard SwiftUI UIKit Ktor Zustand Prisma tRPC SQLAlchemy PyTorch TensorFlow TensorRT FlashAttention ONNX
    sherpa-onnx whisper.cpp Parakeet Moonshine LibriSpeech HuggingFace llama.cpp Ollama vLLM OpenAI Anthropic
    DeepSeek ChatGPT Mistral LangChain LangGraph Qdrant pgvector CUDA CoreML DirectML Vulkan NNAPI WebGPU WebGL
    WebRTC float16 float32 bfloat16 GGUF Safetensors Deepgram LiveKit NumPy SciPy Polars Kubernetes kubectl
    Terraform Pulumi Docker Dockerfile Podman Cloudflare Vercel Supabase Postgres PostgreSQL SQLite MySQL DuckDB
    ClickHouse Redis Valkey Kafka RabbitMQ Prometheus Grafana OpenTelemetry Datadog PagerDuty Nginx Tailscale
    WireGuard GitHub GitLab Bitbucket Playwright gitleaks CodeQL Dependabot GraphQL gRPC Protobuf WebSocket OpenAPI
    JSONL YAML TOML OAuth OAuth2 OIDC HMAC SHA-256 Ed25519 Minisign JSON-RPC dotenv localhost Asyncio Pydantic
    Uniffi Figma Twilio humming_core Humming
""".trimIndent()
private val RAW_STOP_WORDS = """
    about after again against almost along already also always among another answer around asked based because
    become before began begin being below between better beyond black board books bring brown build built called
    cannot carry cause change check child class clean clear close clouds color comes common container containers
    could course cover create doctor doing drawn drink drive early earth eight either enough enter every falls false
    family faster feels field first floor focus force forms found frame front fully funny given gives going good
    grand great green ground group grown hands happy heard heart heavy hello helps hence higher holds homes horse
    hours house human hundred ideas image index inner input inside instead issue items joint judge keeps kinds known
    knows large later laugh layer learn least leave legal level light liked likes linux lists little local locks
    logic longer looks lower maker makes match maybe means meant metal might miles model money month mostly mother
    moved moves music named names needs never newly night noise north noted notes novel number occur often older
    opened order other ought outer owner pages paper parts party passed paths pause peace pedantic people piece
    place plain plans plant plays point power press price print prior prize proof proud prove pulls pulse quick
    quiet quite quote radio raise range rapid ratio reach react reads ready really reason recent record render reply
    report result return right river roads rooms rough round route rules rusty sadly saved scale scene scope score
    seems sense serve seven shall shape share sharp sheet shelf shell shift shine ships shirt shock shoes short
    shown shows sides sight signs since sixth sixty sized sizes skill sleep slide small smart smile smith smoke
    solid solve sorry sound south space spare speak speed spend spent split spoke sport staff stage stand start
    state stays steam steel steps stick still stock stone stood stops store storm story strip stuck study stuff
    style sugar super sweet swift table taken takes talks tasks taste taxes teach teams tears tells terms tests
    thank their theme there these thick thing think third those three threw throw tight times tired title today
    token tools topic tory total touch tough tower track trade train treat trees trend trial tried tries truck truly
    trust truth twice types under union units until upper urban usage users using usual valid value video views
    visit vital voice votes wages waits walks walls wants waste watch water waves weeks weird where which while
    white whole whose wider wishes woman women words works world worry worse worst worth would wound write wrong
    wrote years yield young youth
""".trimIndent()
private data class PhraseRule(val parts: List<String>, val key: String, val written: String, val lower: String)
private data class VocabCand(val idx: Int, val w: String, val low: String, val sdx: String, val u: Boolean)
private data class WsToken(val ws: String, val tok: String, val pre: String, val core: String, val suf: String)
private class VocabIndex(
    val stopWords: Set<String>,
    val phraseByFirst: Map<String, List<PhraseRule>>,
    val exactByLower: Map<String, VocabCand>,
    val fuzzyBySoundex: Map<String, List<VocabCand>>,
    val fuzzyByFirstChar: Map<Char, List<VocabCand>>,
)
private fun asciiUpper(ch: Char): Char = when (ch) {
    in 'a'..'z' -> (ch.code - CASE_DELTA).toChar()
    in 'A'..'Z' -> ch
    else -> '\u0000'
}

private fun osaDistance(a: String, b: String, rows: Array<IntArray>): Int {
    if (a.isEmpty() || b.isEmpty()) return maxOf(a.length, b.length)
    val n = b.length
    val fits = n + 1 <= rows[0].size
    var prev2 = if (fits) rows[0] else IntArray(n + 1)
    var prev1 = if (fits) rows[1] else IntArray(n + 1)
    var curr = if (fits) rows[2] else IntArray(n + 1)
    for (j in 0..n) prev1[j] = j
    for (i in 1..a.length) {
        curr[0] = i
        for (j in 1..n) {
            val cost = if (a[i - 1] == b[j - 1]) 0 else 1
            var v = minOf(prev1[j] + 1, curr[j - 1] + 1, prev1[j - 1] + cost)
            val inBounds = i > 1 && j > 1
            if (inBounds && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) {
                v = minOf(v, prev2[j - 2] + 1)
            }
            curr[j] = v
        }
        val tmp = prev2
        prev2 = prev1
        prev1 = curr
        curr = tmp
    }
    return prev1[n]
}

private fun candPassGate(wl: String, ws: String, c: VocabCand, maxE: Int): Boolean {
    if (wl.isEmpty() || abs(wl.length - c.low.length) > maxE) return false
    val fz = c.u || c.low.count { it.isLetter() } >= MIN_DEV_FUZZY_TERM_LEN
    val sameSdx = ws.isNotEmpty() && ws == c.sdx
    return fz && (c.u || sameSdx || wl[0] == c.low[0])
}

private fun scoreCand(wl: String, ws: String, c: VocabCand, thr: Float, rows: Array<IntArray>): Float? {
    val maxLen = maxOf(wl.length, c.low.length)
    val maxE = if (c.u) ceil(maxLen * thr).toInt() + 1 else maxOf(1, floor(maxLen * DEV_EDIT_RATIO).toInt())
    if (!candPassGate(wl, ws, c, maxE)) return null
    val dist = osaDistance(wl, c.low, rows)
    val singularPlural = dist == 1 && wl.endsWith('s') && !c.low.endsWith('s')
    val rawScore = dist.toFloat() / maxLen.toFloat()
    val sameSdx = ws.isNotEmpty() && ws == c.sdx
    val weighted = if (sameSdx) rawScore * SOUNDEX_BONUS else rawScore
    val limit = if (c.u) thr else minOf(thr, DEV_SCORE_LIMIT)
    val ok = (!singularPlural || c.u) && (c.u || rawScore <= DEV_MAX_RAW_SCORE)
    return if (dist <= maxE && ok && weighted < limit) weighted else null
}
internal object DevVocab {
    private val wsRegex = Regex("\\s+")
    private val index: VocabIndex by lazy {
        val stops = RAW_STOP_WORDS.split(wsRegex).filterTo(HashSet()) { it.isNotEmpty() }
        val phraseGroups = HashMap<String, MutableList<PhraseRule>>()
        for (entry in RAW_PHRASES.replace("\n", "").split('|')) {
            val eq = entry.indexOf('=')
            if (eq <= 0) continue
            val sp = entry.substring(0, eq)
            val wr = entry.substring(eq + 1)
            val parts = sp.split(' ')
            phraseGroups.getOrPut(parts[0]) { ArrayList() }.add(PhraseRule(parts, sp, wr, wr.lowercase()))
        }
        val phraseByFirst = phraseGroups.mapValues { (_, list) -> list.sortedByDescending { it.parts.size } }
        val terms = RAW_TERMS.split(wsRegex).filter { it.isNotEmpty() }
        val exact = HashMap<String, VocabCand>(terms.size)
        val bySoundex = HashMap<String, MutableList<VocabCand>>()
        val byFirst = HashMap<Char, MutableList<VocabCand>>()
        var nextIdx = 0
        for (term in terms) {
            val low = term.lowercase()
            val alpha = low.count { it.isLetter() }
            val eligible = ' ' !in low && alpha >= MIN_TERM_ALPHA_LEN
            if (eligible && low !in stops && !exact.containsKey(low)) {
                val fz = alpha >= MIN_DEV_FUZZY_TERM_LEN
                val cand = VocabCand(nextIdx++, term, low, soundexCode(low), false)
                exact[low] = cand
                if (fz) {
                    if (cand.sdx.isNotEmpty()) bySoundex.getOrPut(cand.sdx) { ArrayList() }.add(cand)
                    byFirst.getOrPut(low[0]) { ArrayList() }.add(cand)
                }
            }
        }
        VocabIndex(stops, phraseByFirst, exact, bySoundex, byFirst)
    }
    fun clean(raw: String, userReplacements: List<Pair<String, String>> = emptyList()): String {
        val afterUser = TextCleanup.replacePhrases(raw, userReplacements)
        val excluded = HashSet<String>(userReplacements.size * 2)
        for ((spoken, written) in userReplacements) {
            spoken.trim().lowercase().takeIf { it.isNotEmpty() }?.let { excluded.add(it) }
            written.trim().lowercase().takeIf { it.isNotEmpty() }?.let { excluded.add(it) }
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
        val userExact = LinkedHashMap<String, VocabCand>()
        for (rawTerm in userTerms) {
            val w = rawTerm.trim()
            val low = w.lowercase()
            val ok = w.isNotEmpty() && '{' !in w && '}' !in w && w.none { it.isWhitespace() }
            if (ok && low.count { it.isLetter() } >= MIN_TERM_ALPHA_LEN && !userExact.containsKey(low)) {
                userExact[low] = VocabCand(userExact.size, w, low, soundexCode(low), true)
            }
        }
        val clamped = fuzzyThreshold.coerceIn(0f, MAX_FUZZY_THRESHOLD)
        val hasCands = userExact.isNotEmpty() || (devPack && index.exactByLower.isNotEmpty())
        return if (!hasCands || clamped <= 0f) {
            afterPhrases
        } else {
            applyFuzzyWords(afterPhrases, userExact, devPack, clamped, excludedLowercase)
        }
    }
    fun soundexCode(word: String): String {
        val out = CharArray(SOUNDEX_LEN) { '0' }
        var idx = 0
        var prev = '0'
        var pos = 0
        while (pos < word.length && idx < SOUNDEX_LEN) {
            val up = asciiUpper(word[pos++])
            if (up != '\u0000') {
                val d = SOUNDEX_TABLE[up - 'A']
                val first = idx == 0
                if (first) {
                    out[idx++] = up
                } else if (d != '0' && d != prev) {
                    out[idx++] = d
                }
                if (first || (up != 'H' && up != 'W')) prev = d
            }
        }
        return if (idx == 0) "" else String(out)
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
            val core = tok.substring(pre.length, (tok.length - suf.length).coerceAtLeast(pre.length)).lowercase()
            out.add(WsToken(text.substring(wsStart, tokStart), tok, pre, core, suf))
        }
        return out
    }
    private fun applyPhraseRules(text: String, ex: Set<String>): String {
        val toks = tokenizeWithWs(text)
        if (toks.isEmpty()) return text
        val out = StringBuilder(text.length + BUILDER_PAD)
        var i = 0
        while (i < toks.size) {
            val m = index.phraseByFirst[toks[i].core]?.firstOrNull { r ->
                val p = r.parts
                r.key !in ex && r.lower !in ex && i + p.size <= toks.size && p.indices.all { j ->
                    val tk = toks[i + j]
                    (j == 0 || tk.pre.isEmpty()) && (j + 1 == p.size || tk.suf.isEmpty()) && tk.core == p[j]
                }
            }
            if (m != null) {
                out.append(toks[i].ws).append(toks[i].pre).append(m.written).append(toks[i + m.parts.size - 1].suf)
                i += m.parts.size
            } else {
                out.append(toks[i].ws).append(toks[i].tok)
                i++
            }
        }
        return out.toString()
    }
    private fun applyFuzzyWords(
        text: String,
        userExact: Map<String, VocabCand>,
        devPack: Boolean,
        threshold: Float,
        ex: Set<String>,
    ): String {
        val tokens = tokenizeWithWs(text)
        val out = StringBuilder(text.length + BUILDER_PAD)
        val rows = Array(OSA_ROWS) { IntArray(MAX_DP_LEN) }
        for (t in tokens) {
            out.append(t.ws)
            val low = t.core
            val alpha = low.count { it.isLetter() }
            val skip = alpha < MIN_TERM_ALPHA_LEN || low in index.stopWords
            val exact = if (skip) {
                null
            } else {
                userExact[low]
                    ?: index.exactByLower[low]?.takeIf { devPack && it.low !in ex && !userExact.containsKey(it.low) }
            }
            val rep = when {
                skip -> null
                exact != null -> exact.w
                else -> bestFuzzyMatch(low, alpha, userExact, devPack, threshold, ex, rows)
            }
            if (rep != null) out.append(t.pre).append(rep).append(t.suf) else out.append(t.tok)
        }
        return out.toString()
    }

    private fun collectFuzzyCands(
        low: String,
        wordSdx: String,
        userExact: Map<String, VocabCand>,
        ex: Set<String>,
        includeDev: Boolean,
    ): List<VocabCand> {
        val cands = ArrayList<VocabCand>(userExact.size + BUILDER_PAD).apply { addAll(userExact.values) }
        if (includeDev) {
            val seen = HashSet<Int>()
            val sdxBucket = wordSdx.takeIf { it.isNotEmpty() }?.let { index.fuzzyBySoundex[it] }
            val chBucket = low.firstOrNull()?.let { index.fuzzyByFirstChar[it] }
            for (b in listOfNotNull(sdxBucket, chBucket)) {
                b.filterTo(cands) { it.low !in ex && !userExact.containsKey(it.low) && seen.add(it.idx) }
            }
        }
        return cands
    }

    @Suppress("LongParameterList")
    private fun bestFuzzyMatch(
        low: String,
        alpha: Int,
        userExact: Map<String, VocabCand>,
        devPack: Boolean,
        threshold: Float,
        ex: Set<String>,
        rows: Array<IntArray>,
    ): String? {
        val wordSdx = soundexCode(low)
        val includeDev = devPack && alpha >= MIN_DEV_FUZZY_INPUT_LEN
        var best: String? = null
        var bestScore = Float.MAX_VALUE
        var bestOrder = Int.MAX_VALUE
        for (c in collectFuzzyCands(low, wordSdx, userExact, ex, includeDev)) {
            val sc = scoreCand(low, wordSdx, c, threshold, rows) ?: continue
            if (sc < bestScore || (sc == bestScore && c.idx < bestOrder)) {
                bestScore = sc
                bestOrder = c.idx
                best = c.w
            }
        }
        return best
    }
}
