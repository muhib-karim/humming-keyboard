import Foundation

/// One personal-dictionary term. Empty `spoken` fixes casing or fuzzy-matches `written` only.
public struct DictionaryEntry: Equatable, Sendable {
    public let spoken, written: String
    public init(spoken: String = "", written: String) { self.spoken = spoken; self.written = written }
}

/// Developer vocabulary & fuzzy phonetic matcher, matching `core/src/vocab.rs`.
public enum DevVocab {
    private struct PhraseRule { let parts: [String]; let spoken, written, writtenLower: String }
    private struct VocabCandidate {
        let written, lower: String; let lowerScalars: [Unicode.Scalar]; let soundex: [UInt8]; let fromUser, fuzzyEligible: Bool
    }
    private struct StaticIndex {
        let phraseRules: [(spoken: String, written: String)]
        let phrasesByFirst: [String: [PhraseRule]]
        let vocabPack: [String]
        let stopWords: Set<String>
        let packCandidates: [VocabCandidate]
        let packExact: [String: String]
        init() {
            let rawPhrases = "visual studio code=VS Code;sherpa o n n x=sherpa-onnx;tailwind c s s=Tailwind CSS;post gre s q l=PostgreSQL;post res q l=PostgreSQL;right-ahead logging=write-ahead logging;right ahead logging=write-ahead logging;rightite ahead logging=write-ahead logging;git hub actions=GitHub Actions;github actions=GitHub Actions;sherpa on x=sherpa-onnx;parakeet t d t=Parakeet TDT;whisper c p p=whisper.cpp;s u p a base=Supabase;o auth two=OAuth2;o auth 2=OAuth2;fast a p i=FastAPI;rest a p i=REST API;chat g p t=ChatGPT;web r t c=WebRTC;web g p u=WebGPU;g r p c=gRPC;c i c d=CI/CD;ci cd=CI/CD;tailwind css=Tailwind CSS;hugging face=Hugging Face;web assembly=WebAssembly;sherpa onnx=sherpa-onnx;sherpa ang's=sherpa-onnx;sherpa anx=sherpa-onnx;sherput as=sherpa-onnx;docker compompose=Docker Compose;docker compose=Docker Compose;barrow checker=borrow checker;fatlink time=fat link time;cube cuddle=kubectl;kube cuddle=kubectl;kube control=kubectl;type script=TypeScript;java script=JavaScript;post gres=PostgreSQL;post gress=PostgreSQL;post resql=PostgreSQL;my s q l=MySQL;my sequel=MySQL;s q lite=SQLite;sequel lite=SQLite;graph q l=GraphQL;json rpc=JSON-RPC;json l=JSONL;tensor flow=TensorFlow;pie torch=PyTorch;p y torch=PyTorch;open a i=OpenAI;oauth 2=OAuth2;o auth=OAuth;web rtc=WebRTC;web gpu=WebGPU;web socket=WebSocket;web sockets=WebSockets;flloat sixteen=float16;float sixteen=float16;float 16=float16;float 32=float32;bfloat 16=bfloat16;proto buff=Protobuf;proto buf=Protobuf;terra form=Terraform;tail wind=Tailwind;cloud flare=Cloudflare;super base=Supabase;git hub=GitHub;git lab=GitLab;bit bucket=Bitbucket;next j s=Next.js;node j s=Node.js;p y o 3=PyO3;pie o 3=PyO3;m c p=MCP;dev ops=DevOps;sha 256=SHA256;dot env=.env;humming keyboard=Humming Keyboard"
            let rawVocab = "TypeScript JavaScript Python Kotlin Golang Cython WebAssembly Wasm Wasmtime Wasmer Node.js Deno rustc clippy rustfmt maturin PyO3 PyPI pytest Gradle CMake Bazel Webpack Vite Vitest esbuild Rollup Turborepo Turbopack pnpm Tauri Next.js Svelte SvelteKit SolidJS HTMX Tailwind TailwindCSS FastAPI Django Axum Tokio Serde Jetpack FlorisBoard SwiftUI UIKit Ktor Zustand Prisma tRPC SQLAlchemy PyTorch TensorFlow TensorRT FlashAttention ONNX sherpa-onnx whisper.cpp Parakeet Moonshine LibriSpeech HuggingFace llama.cpp Ollama vLLM OpenAI Anthropic DeepSeek ChatGPT Mistral LangChain LangGraph Qdrant pgvector CUDA CoreML DirectML Vulkan NNAPI WebGPU WebGL WebRTC float16 float32 bfloat16 GGUF Safetensors Deepgram LiveKit NumPy SciPy Polars Kubernetes kubectl Terraform Pulumi Docker Dockerfile Podman Cloudflare Vercel Supabase Postgres PostgreSQL SQLite MySQL DuckDB ClickHouse Redis Valkey Kafka RabbitMQ Prometheus Grafana OpenTelemetry Datadog PagerDuty Nginx Tailscale WireGuard GitHub GitLab Bitbucket Playwright gitleaks CodeQL Dependabot GraphQL gRPC Protobuf WebSocket OpenAPI JSONL YAML TOML OAuth OAuth2 OIDC HMAC SHA-256 Ed25519 Minisign JSON-RPC dotenv localhost Asyncio Pydantic Uniffi Figma Twilio humming_core Humming"
            let rawStop = "about after again against almost along already also always among another answer around asked based because become before began begin being below between better beyond black board books bring brown build built called cannot carry cause change check child class clean clear close clouds color comes common container containers could course cover create doctor doing drawn drink drive early earth eight either enough enter every falls false family faster feels field first floor focus force forms found frame front fully funny given gives going good grand great green ground group grown hands happy heard heart heavy hello helps hence higher holds homes horse hours house human hundred ideas image index inner input inside instead issue items joint judge keeps kinds known knows large later laugh layer learn least leave legal level light liked likes linux lists little local locks logic longer looks lower maker makes match maybe means meant metal might miles model money month mostly mother moved moves music named names needs never newly night noise north noted notes novel number occur often older opened order other ought outer owner pages paper parts party passed paths pause peace pedantic people piece place plain plans plant plays point power press price print prior prize proof proud prove pulls pulse quick quiet quite quote radio raise range rapid ratio reach react reads ready really reason recent record render reply report result return right river roads rooms rough round route rules rusty sadly saved scale scene scope score seems sense serve seven shall shape share sharp sheet shelf shell shift shine ships shirt shock shoes short shown shows sides sight signs since sixth sixty sized sizes skill sleep slide small smart smile smith smoke solid solve sorry sound south space spare speak speed spend spent split spoke sport staff stage stand start state stays steam steel steps stick still stock stone stood stops store storm story strip stuck study stuff style sugar super sweet swift table taken takes talks tasks taste taxes teach teams tears tells terms tests thank their theme there these thick thing think third those three threw throw tight times tired title today token tools topic tory total touch tough tower track trade train treat trees trend trial tried tries truck truly trust truth twice types under union units until upper urban usage users using usual valid value video views visit vital voice votes wages waits walks walls wants waste watch water waves weeks weird where which while white whole whose wider wishes woman women words works world worry worse worst worth would wound write wrong wrote years yield young youth"
            let phrases = rawPhrases.split(separator: ";").compactMap { pair -> (spoken: String, written: String)? in
                let kv = pair.split(separator: "=", maxSplits: 1)
                return kv.count == 2 ? (spoken: String(kv[0]), written: String(kv[1])) : nil
            }
            phraseRules = phrases
            var byFirst: [String: [PhraseRule]] = [:]
            for (spoken, written) in phrases {
                let parts = spoken.split { $0.isWhitespace }.map(String.init)
                if let first = parts.first {
                    byFirst[first, default: []].append(PhraseRule(parts: parts, spoken: spoken, written: written, writtenLower: written.lowercased()))
                }
            }
            phrasesByFirst = byFirst.mapValues { $0.sorted { $0.parts.count > $1.parts.count } }
            vocabPack = rawVocab.split { $0.isWhitespace }.map(String.init)
            let stop = Set(rawStop.split { $0.isWhitespace }.map(String.init))
            stopWords = stop
            var cands: [VocabCandidate] = [], exact: [String: String] = [:]
            for term in vocabPack {
                guard let c = DevVocab.makeCandidate(term, fromUser: false, stopWords: stop), exact[c.lower] == nil else { continue }
                exact[c.lower] = term; cands.append(c)
            }
            packCandidates = cands; packExact = exact
        }
    }

    private static let index = StaticIndex()
    private static let sdxMap = Array("01230120022455012623010202".utf8)
    public static var phraseRules: [(spoken: String, written: String)] { index.phraseRules }
    public static var vocabPack: [String] { index.vocabPack }

    public static func clean(_ text: String, userEntries: [DictionaryEntry] = [], devPack: Bool = true,
                             fuzzyThreshold: Float = 0.25, excludedLowercase: [String] = []) -> String {
        if text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { return text }
        let excluded = Set(excludedLowercase)
        let afterPhrases = devPack ? applyPhraseRules(text, excluded: excluded) : text
        return applyFuzzyWords(afterPhrases, userEntries: userEntries, devPack: devPack, threshold: fuzzyThreshold, excluded: excluded)
    }

    public static func applyVocab(_ text: String, userEntries: [DictionaryEntry] = [], devPack: Bool = true,
                                  fuzzyThreshold: Float = 0.25, excludedLowercase: [String] = []) -> String {
        clean(text, userEntries: userEntries, devPack: devPack, fuzzyThreshold: fuzzyThreshold, excludedLowercase: excludedLowercase)
    }

    /// Canonical casing for an exact developer vocabulary term (case-insensitive).
    public static func canonicalTerm(for word: String) -> String? {
        index.packExact[word.lowercased()]
    }

    /// Pure ASCII Soundex encoding returning 4 bytes (all zero if empty or non-ASCII).
    public static func soundexCode(_ word: String) -> [UInt8] {
        var out: [UInt8] = [0, 0, 0, 0], idx = 0, prev: UInt8 = 0
        for b in word.utf8 {
            let u = (0x61...0x7A).contains(b) ? (b - 32) : b
            guard (0x41...0x5A).contains(u) else { continue }
            let d = sdxMap[Int(u - 0x41)]
            if idx == 0 { out = [u, 0x30, 0x30, 0x30]; idx = 1; prev = d }
            else if idx < 4 {
                if d != 0x30 && d != prev { out[idx] = d; idx += 1 }
                if u != 0x48 && u != 0x57 { prev = d }
            } else { break }
        }
        return out
    }

    private static func alphaCount(_ s: String) -> Int { s.unicodeScalars.filter { $0.properties.isAlphabetic }.count }

    private static func makeCandidate(_ raw: String, fromUser: Bool, stopWords: Set<String> = []) -> VocabCandidate? {
        let w = fromUser ? raw.trimmingCharacters(in: .whitespacesAndNewlines) : raw
        if w.isEmpty || (fromUser && (w.contains("{") || w.contains("}") || w.unicodeScalars.contains(where: { $0.properties.isWhitespace }))) { return nil }
        let lower = w.lowercased(), nAlpha = alphaCount(lower)
        if nAlpha < 4 || (!fromUser && (lower.contains(" ") || stopWords.contains(lower))) { return nil }
        return VocabCandidate(written: w, lower: lower, lowerScalars: Array(lower.unicodeScalars),
                              soundex: soundexCode(lower), fromUser: fromUser, fuzzyEligible: fromUser || nAlpha >= 7)
    }

    private static func applyPhraseRules(_ text: String, excluded: Set<String>) -> String {
        let tokens = tokenizeWithWhitespace(text)
        if tokens.isEmpty { return text }
        let parsed = tokens.map { pair -> (pre: String, coreLower: String, suf: String) in
            let (pre, core, suf) = extractPunctuation(pair.tok)
            return (pre, core.lowercased(), suf)
        }
        var out = ""; out.reserveCapacity(text.count + 16)
        var i = 0
        while i < tokens.count {
            var matched: (count: Int, written: String, endSuf: String)?
            if parsed[i].suf.isEmpty, let bucket = index.phrasesByFirst[parsed[i].coreLower] {
                for rule in bucket {
                    let k = rule.parts.count
                    if i + k > tokens.count { continue }
                    if !excluded.isEmpty && (excluded.contains(rule.spoken) || excluded.contains(rule.writtenLower)) { continue }
                    var ok = true
                    for j in 1..<k {
                        let item = parsed[i + j]
                        let badPunct = j + 1 < k ? (!item.pre.isEmpty || !item.suf.isEmpty) : !item.pre.isEmpty
                        if badPunct || item.coreLower != rule.parts[j] { ok = false; break }
                    }
                    if ok { matched = (k, rule.written, parsed[i + k - 1].suf); break }
                }
            }
            if let m = matched { out += tokens[i].ws + parsed[i].pre + m.written + m.endSuf; i += m.count }
            else { out += tokens[i].ws + tokens[i].tok; i += 1 }
        }
        return out
    }

    private static func applyFuzzyWords(_ text: String, userEntries: [DictionaryEntry], devPack: Bool,
                                        threshold: Float, excluded: Set<String>) -> String {
        var userCands: [VocabCandidate] = [], userExact: [String: String] = [:]
        for entry in userEntries {
            guard let c = makeCandidate(entry.written, fromUser: true), userExact[c.lower] == nil else { continue }
            userExact[c.lower] = c.written; userCands.append(c)
        }
        if threshold <= 0 || (!devPack && userCands.isEmpty) { return text }
        let clamped = min(max(threshold, 0.0), 0.5), zeroSdx: [UInt8] = [0, 0, 0, 0], asciiS = Unicode.Scalar(0x73)!
        var p2 = [Int](repeating: 0, count: 64), p1 = p2, cur = p2, out = ""
        out.reserveCapacity(text.count + 16)
        for (ws, tok) in tokenizeWithWhitespace(text) {
            out += ws
            let (pre, core, suf) = extractPunctuation(tok)
            let coreLower = core.lowercased(), nAlpha = alphaCount(coreLower)
            if nAlpha < 4 || index.stopWords.contains(coreLower) { out += tok; continue }
            if let exact = userExact[coreLower] ?? (devPack && !excluded.contains(coreLower) ? index.packExact[coreLower] : nil) {
                out += pre + exact + suf; continue
            }
            let wordSoundex = soundexCode(coreLower), wordChars = Array(coreLower.unicodeScalars)
            var best: String?, bestScore = Float.greatestFiniteMagnitude
            func consider(_ cand: VocabCandidate) {
                if !cand.fuzzyEligible || (!cand.fromUser && nAlpha < 6) { return }
                let candChars = cand.lowerScalars, maxLen = max(wordChars.count, candChars.count)
                if maxLen == 0 { return }
                let maxEdits = cand.fromUser ? Int((Float(maxLen) * clamped).rounded(.up)) + 1 : Int(max((Float(maxLen) * 0.25).rounded(.down), 1.0))
                if abs(wordChars.count - candChars.count) > maxEdits { return }
                let sameSdx = wordSoundex != zeroSdx && wordSoundex == cand.soundex
                if !cand.fromUser && !sameSdx && wordChars.first != candChars.first { return }
                guard let dist = osaDistance(wordChars, candChars, maxDist: maxEdits, p2: &p2, p1: &p1, cur: &cur) else { return }
                if !cand.fromUser && wordChars.last == asciiS && candChars.last != asciiS && dist == 1 { return }
                let rawScore = Float(dist) / Float(maxLen)
                if !cand.fromUser && rawScore > 0.30 { return }
                let weighted = sameSdx ? rawScore * 0.55 : rawScore, limit = cand.fromUser ? clamped : min(clamped, 0.22)
                if weighted < limit && weighted < bestScore { bestScore = weighted; best = cand.written }
            }
            for cand in userCands { consider(cand) }
            if devPack && nAlpha >= 6 {
                for cand in index.packCandidates where !excluded.contains(cand.lower) && userExact[cand.lower] == nil { consider(cand) }
            }
            out += best.map { pre + $0 + suf } ?? tok
        }
        return out
    }

    private static func tokenizeWithWhitespace(_ text: String) -> [(ws: String, tok: String)] {
        let scalars = text.unicodeScalars, end = scalars.endIndex
        var out: [(String, String)] = [], pos = scalars.startIndex
        while pos < end {
            let wsStart = pos
            while pos < end && scalars[pos].properties.isWhitespace { pos = scalars.index(after: pos) }
            let tokStart = pos
            while pos < end && !scalars[pos].properties.isWhitespace { pos = scalars.index(after: pos) }
            if tokStart < pos || wsStart < tokStart { out.append((String(scalars[wsStart..<tokStart]), String(scalars[tokStart..<pos]))) }
        }
        return out
    }

    private static func isAlphanumeric(_ s: Unicode.Scalar) -> Bool { s.properties.isAlphabetic || s.properties.numericType != nil }

    private static func extractPunctuation(_ word: String) -> (pre: String, core: String, suf: String) {
        let s = word.unicodeScalars
        guard let a = s.firstIndex(where: isAlphanumeric), let b = s.lastIndex(where: isAlphanumeric) else { return (word, "", "") }
        let end = s.index(after: b)
        return (String(s[..<a]), String(s[a..<end]), String(s[end...]))
    }

    private static func osaDistance(_ a: [Unicode.Scalar], _ b: [Unicode.Scalar], maxDist: Int,
                                    p2: inout [Int], p1: inout [Int], cur: inout [Int]) -> Int? {
        let m = a.count, n = b.count
        if abs(m - n) > maxDist { return nil }
        if m == 0 { return n <= maxDist ? n : nil }
        if n == 0 { return m <= maxDist ? m : nil }
        if p1.count <= n { p2 = [Int](repeating: 0, count: n + 1); p1 = p2; cur = p2 }
        for j in 0...n { p2[j] = 0; p1[j] = j }
        for i in 1...m {
            cur[0] = i
            for j in 1...n {
                var v = min(p1[j] + 1, cur[j - 1] + 1, p1[j - 1] + (a[i - 1] == b[j - 1] ? 0 : 1))
                if i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1] { v = min(v, p2[j - 2] + 1) }
                cur[j] = v
            }
            swap(&p2, &p1); swap(&p1, &cur)
        }
        return p1[n] <= maxDist ? p1[n] : nil
    }
}
