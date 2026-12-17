import Foundation

/// One personal-dictionary term. `spoken` is matched case-insensitively as a whole phrase and replaced by
/// `written`. Leave `spoken` empty to only fix casing or fuzzy-match `written` (e.g. "github" -> "GitHub").
public struct DictionaryEntry: Equatable, Sendable {
    public let spoken: String
    public let written: String

    public init(spoken: String = "", written: String) {
        self.spoken = spoken
        self.written = written
    }
}

/// Developer vocabulary & fuzzy phonetic matcher, matching `core/src/vocab.rs`.
///
/// Combines multi-word spoken phrase fusion (e.g. `"git hub"` -> `"GitHub"`,
/// `"cube cuddle"` -> `"kubectl"`), a curated ~140-term developer vocabulary pack,
/// and bounded Soundex + weighted Levenshtein matching with strict stop-word and
/// plural/short-word safeguards so everyday speech stays untouched.
public enum DevVocab {
    /// Curated spoken multi-word -> compound developer token rules.
    /// Matched longest-first at whole-word boundaries before fuzzy word-level correction.
    public static let phraseRules: [(spoken: String, written: String)] = [
        ("visual studio code", "VS Code"),
        ("sherpa o n n x", "sherpa-onnx"),
        ("tailwind c s s", "Tailwind CSS"),
        ("post gre s q l", "PostgreSQL"),
        ("post res q l", "PostgreSQL"),
        ("right-ahead logging", "write-ahead logging"),
        ("right ahead logging", "write-ahead logging"),
        ("rightite ahead logging", "write-ahead logging"),
        ("git hub actions", "GitHub Actions"),
        ("github actions", "GitHub Actions"),
        ("sherpa on x", "sherpa-onnx"),
        ("parakeet t d t", "Parakeet TDT"),
        ("whisper c p p", "whisper.cpp"),
        ("s u p a base", "Supabase"),
        ("o auth two", "OAuth2"),
        ("o auth 2", "OAuth2"),
        ("fast a p i", "FastAPI"),
        ("rest a p i", "REST API"),
        ("chat g p t", "ChatGPT"),
        ("web r t c", "WebRTC"),
        ("web g p u", "WebGPU"),
        ("g r p c", "gRPC"),
        ("c i c d", "CI/CD"),
        ("ci cd", "CI/CD"),
        ("tailwind css", "Tailwind CSS"),
        ("hugging face", "Hugging Face"),
        ("web assembly", "WebAssembly"),
        ("sherpa onnx", "sherpa-onnx"),
        ("sherpa ang's", "sherpa-onnx"),
        ("sherpa anx", "sherpa-onnx"),
        ("sherput as", "sherpa-onnx"),
        ("docker compompose", "Docker Compose"),
        ("docker compose", "Docker Compose"),
        ("barrow checker", "borrow checker"),
        ("fatlink time", "fat link time"),
        ("cube cuddle", "kubectl"),
        ("kube cuddle", "kubectl"),
        ("kube control", "kubectl"),
        ("type script", "TypeScript"),
        ("java script", "JavaScript"),
        ("post gres", "PostgreSQL"),
        ("post gress", "PostgreSQL"),
        ("post resql", "PostgreSQL"),
        ("my s q l", "MySQL"),
        ("my sequel", "MySQL"),
        ("s q lite", "SQLite"),
        ("sequel lite", "SQLite"),
        ("graph q l", "GraphQL"),
        ("json rpc", "JSON-RPC"),
        ("json l", "JSONL"),
        ("tensor flow", "TensorFlow"),
        ("pie torch", "PyTorch"),
        ("p y torch", "PyTorch"),
        ("open a i", "OpenAI"),
        ("oauth 2", "OAuth2"),
        ("o auth", "OAuth"),
        ("web rtc", "WebRTC"),
        ("web gpu", "WebGPU"),
        ("web socket", "WebSocket"),
        ("web sockets", "WebSockets"),
        ("flloat sixteen", "float16"),
        ("float sixteen", "float16"),
        ("float 16", "float16"),
        ("float 32", "float32"),
        ("bfloat 16", "bfloat16"),
        ("proto buff", "Protobuf"),
        ("proto buf", "Protobuf"),
        ("terra form", "Terraform"),
        ("tail wind", "Tailwind"),
        ("cloud flare", "Cloudflare"),
        ("super base", "Supabase"),
        ("git hub", "GitHub"),
        ("git lab", "GitLab"),
        ("bit bucket", "Bitbucket"),
        ("next j s", "Next.js"),
        ("node j s", "Node.js"),
        ("p y o 3", "PyO3"),
        ("pie o 3", "PyO3"),
        ("m c p", "MCP"),
        ("dev ops", "DevOps"),
        ("sha 256", "SHA256"),
        ("dot env", ".env"),
        ("humming keyboard", "Humming Keyboard"),
    ]

    /// Curated canonical developer & AI vocabulary pack (153 terms).
    /// Fuzzy matching only triggers against distinctive terms (`alphaLen >= 7`) unless exact-cased,
    /// and never overwrites everyday English stop words or common short homophones.
    public static let vocabPack: [String] = [
        // Languages, runtimes & build tools (generic prose homophones omitted so literature stays untouched)
        "TypeScript",
        "JavaScript",
        "Python",
        "Kotlin",
        "Golang",
        "Cython",
        "WebAssembly",
        "Wasm",
        "Wasmtime",
        "Wasmer",
        "Node.js",
        "Deno",
        "rustc",
        "clippy",
        "rustfmt",
        "maturin",
        "PyO3",
        "PyPI",
        "pytest",
        "Gradle",
        "CMake",
        "Bazel",
        "Webpack",
        "Vite",
        "Vitest",
        "esbuild",
        "Rollup",
        "Turborepo",
        "Turbopack",
        "pnpm",
        // Frameworks & desktop/mobile stacks
        "Tauri",
        "Next.js",
        "Svelte",
        "SvelteKit",
        "SolidJS",
        "HTMX",
        "Tailwind",
        "TailwindCSS",
        "FastAPI",
        "Django",
        "Axum",
        "Tokio",
        "Serde",
        "Jetpack",
        "FlorisBoard",
        "SwiftUI",
        "UIKit",
        "Ktor",
        "Zustand",
        "Prisma",
        "tRPC",
        "SQLAlchemy",
        // AI, speech & ML stack
        "PyTorch",
        "TensorFlow",
        "TensorRT",
        "FlashAttention",
        "ONNX",
        "sherpa-onnx",
        "whisper.cpp",
        "Parakeet",
        "Moonshine",
        "LibriSpeech",
        "HuggingFace",
        "llama.cpp",
        "Ollama",
        "vLLM",
        "OpenAI",
        "Anthropic",
        "DeepSeek",
        "ChatGPT",
        "Mistral",
        "LangChain",
        "LangGraph",
        "Qdrant",
        "pgvector",
        "CUDA",
        "CoreML",
        "DirectML",
        "Vulkan",
        "NNAPI",
        "WebGPU",
        "WebGL",
        "WebRTC",
        "float16",
        "float32",
        "bfloat16",
        "GGUF",
        "Safetensors",
        "Deepgram",
        "LiveKit",
        "NumPy",
        "SciPy",
        "Polars",
        // Cloud, Infra, DevOps & K8s
        "Kubernetes",
        "kubectl",
        "Terraform",
        "Pulumi",
        "Docker",
        "Dockerfile",
        "Podman",
        "Cloudflare",
        "Vercel",
        "Supabase",
        "Postgres",
        "PostgreSQL",
        "SQLite",
        "MySQL",
        "DuckDB",
        "ClickHouse",
        "Redis",
        "Valkey",
        "Kafka",
        "RabbitMQ",
        "Prometheus",
        "Grafana",
        "OpenTelemetry",
        "Datadog",
        "PagerDuty",
        "Nginx",
        "Tailscale",
        "WireGuard",
        // Protocols, formats & workflows
        "GitHub",
        "GitLab",
        "Bitbucket",
        "Playwright",
        "gitleaks",
        "CodeQL",
        "Dependabot",
        "GraphQL",
        "gRPC",
        "Protobuf",
        "WebSocket",
        "OpenAPI",
        "JSONL",
        "YAML",
        "TOML",
        "OAuth",
        "OAuth2",
        "OIDC",
        "HMAC",
        "SHA-256",
        "Ed25519",
        "Minisign",
        "JSON-RPC",
        "dotenv",
        "localhost",
        "Asyncio",
        "Pydantic",
        "Uniffi",
        "Figma",
        "Twilio",
        "humming_core",
        "Humming",
    ]

    private static let ambiguousCommonEnglish: Set<String> = [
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
    ]

    /// Normalizes common ASCII/English spoken dev phrases + optional user dictionary +
    /// fuzzy phonetic word matching (bounded Levenshtein + Soundex).
    public static func clean(
        _ text: String,
        userEntries: [DictionaryEntry] = [],
        devPack: Bool = true,
        fuzzyThreshold: Float = 0.25,
        excludedLowercase: [String] = []
    ) -> String {
        if text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return text
        }

        let afterPhrases = devPack
            ? applyPhraseRules(text, rules: phraseRules, excludedLowercase: excludedLowercase)
            : text

        let candidates = buildCandidates(
            userEntries: userEntries,
            devPack: devPack,
            excludedLowercase: excludedLowercase
        )
        if candidates.isEmpty || fuzzyThreshold <= 0 {
            return afterPhrases
        }
        let clamped = min(max(fuzzyThreshold, 0.0), 0.5)
        return applyFuzzyWords(afterPhrases, candidates: candidates, threshold: clamped)
    }

    /// Alias matching Rust's `apply_vocab` / `apply_vocab_filtered`.
    public static func applyVocab(
        _ text: String,
        userEntries: [DictionaryEntry] = [],
        devPack: Bool = true,
        fuzzyThreshold: Float = 0.25,
        excludedLowercase: [String] = []
    ) -> String {
        clean(
            text,
            userEntries: userEntries,
            devPack: devPack,
            fuzzyThreshold: fuzzyThreshold,
            excludedLowercase: excludedLowercase
        )
    }

    /// Pure ASCII Soundex encoding returning 4 bytes (all zero if empty or non-ASCII).
    public static func soundexCode(_ word: String) -> [UInt8] {
        var letters: [UInt8] = []
        letters.reserveCapacity(word.utf8.count)
        for b in word.utf8 {
            if (0x41...0x5A).contains(b) || (0x61...0x7A).contains(b) {
                letters.append(b)
            }
        }
        guard let first = letters.first else {
            return [0, 0, 0, 0]
        }
        var out: [UInt8] = [asciiUpper(first), 0x30, 0x30, 0x30]
        var idx = 1
        var prev = soundexDigit(first)

        for b in letters.dropFirst() {
            if idx >= 4 { break }
            let d = soundexDigit(b)
            if d != 0x30 && d != prev {
                out[idx] = d
                idx += 1
            }
            let u = asciiUpper(b)
            if u != 0x48 && u != 0x57 { // H, W
                prev = d
            }
        }
        return out
    }

    private struct VocabCandidate {
        let written: String
        let lower: String
        let lowerScalars: [Unicode.Scalar]
        let soundex: [UInt8]
        let fromUser: Bool
        let fuzzyEligible: Bool
    }

    private static func buildCandidates(
        userEntries: [DictionaryEntry],
        devPack: Bool,
        excludedLowercase: [String]
    ) -> [VocabCandidate] {
        let excluded = Set(excludedLowercase)
        var out: [VocabCandidate] = []
        var seen: Set<String> = []

        for entry in userEntries {
            let w = entry.written.trimmingCharacters(in: .whitespacesAndNewlines)
            if w.isEmpty || w.contains("{") || w.contains("}") || w.unicodeScalars.contains(where: { $0.properties.isWhitespace }) {
                continue
            }
            let lower = w.lowercased()
            let alphaLen = lower.unicodeScalars.filter { $0.properties.isAlphabetic }.count
            if alphaLen < 4 { continue }
            if seen.insert(lower).inserted {
                out.append(VocabCandidate(
                    written: w,
                    lower: lower,
                    lowerScalars: Array(lower.unicodeScalars),
                    soundex: soundexCode(lower),
                    fromUser: true,
                    fuzzyEligible: true
                ))
            }
        }

        if devPack {
            for term in vocabPack {
                let lower = term.lowercased()
                let alphaLen = lower.unicodeScalars.filter { $0.properties.isAlphabetic }.count
                // Short 4..=6 char built-in dev tokens normalize on exact lowercase match only;
                // fuzzy spelling correction is restricted to distinctive >= 7 char technical identifiers.
                if lower.contains(" ")
                    || alphaLen < 4
                    || ambiguousCommonEnglish.contains(lower)
                    || excluded.contains(lower)
                {
                    continue
                }
                if seen.insert(lower).inserted {
                    out.append(VocabCandidate(
                        written: term,
                        lower: lower,
                        lowerScalars: Array(lower.unicodeScalars),
                        soundex: soundexCode(lower),
                        fromUser: false,
                        fuzzyEligible: alphaLen >= 7
                    ))
                }
            }
        }
        return out
    }

    private static func applyPhraseRules(
        _ text: String,
        rules: [(spoken: String, written: String)],
        excludedLowercase: [String]
    ) -> String {
        let tokens = tokenizeWithWhitespace(text)
        if tokens.isEmpty { return text }
        let excluded = Set(excludedLowercase)

        let ruleParts: [(parts: [String], written: String)] = rules.compactMap { rule in
            if excluded.contains(rule.spoken) || excluded.contains(rule.written.lowercased()) {
                return nil
            }
            let parts = rule.spoken.split(whereSeparator: { $0.isWhitespace }).map(String.init)
            return (parts, rule.written)
        }

        let parsed: [(ws: String, pre: String, coreLower: String, suf: String)] = tokens.map { pair in
            let (pre, core, suf) = extractPunctuation(pair.tok)
            return (pair.ws, pre, core.lowercased(), suf)
        }

        var out = ""
        out.reserveCapacity(text.count + 16)
        var i = 0
        while i < tokens.count {
            var matched: (count: Int, written: String, endSuf: String)?
            for rule in ruleParts {
                let k = rule.parts.count
                if i + k > tokens.count { continue }
                var ok = true
                for j in 0..<k {
                    let item = parsed[i + j]
                    if j == 0 && !item.suf.isEmpty { ok = false; break }
                    if j > 0 && j + 1 < k && (!item.pre.isEmpty || !item.suf.isEmpty) { ok = false; break }
                    if j + 1 == k && !item.pre.isEmpty { ok = false; break }
                    if item.coreLower != rule.parts[j] { ok = false; break }
                }
                if ok {
                    matched = (k, rule.written, parsed[i + k - 1].suf)
                    break
                }
            }
            if let m = matched {
                out += tokens[i].ws
                out += parsed[i].pre
                out += m.written
                out += m.endSuf
                i += m.count
            } else {
                out += tokens[i].ws
                out += tokens[i].tok
                i += 1
            }
        }
        return out
    }

    private static func applyFuzzyWords(
        _ text: String,
        candidates: [VocabCandidate],
        threshold: Float
    ) -> String {
        var out = ""
        out.reserveCapacity(text.count + 16)
        let zeroSdx: [UInt8] = [0, 0, 0, 0]
        let asciiS = Unicode.Scalar(0x73)!

        for (ws, tok) in tokenizeWithWhitespace(text) {
            out += ws
            let (pre, core, suf) = extractPunctuation(tok)
            let coreLower = core.lowercased()
            let alphaCount = coreLower.unicodeScalars.filter { $0.properties.isAlphabetic }.count

            if alphaCount < 4 || ambiguousCommonEnglish.contains(coreLower) {
                out += tok
                continue
            }

            // Exact lower match preserves canonical developer/user casing directly.
            if let exact = candidates.first(where: { $0.lower == coreLower }) {
                out += pre
                out += exact.written
                out += suf
                continue
            }

            // Guard built-in dev fuzzy matching more tightly than explicit user entries.
            let wordSoundex = soundexCode(coreLower)
            let wordChars = Array(coreLower.unicodeScalars)
            var best: String?
            var bestScore = Float.greatestFiniteMagnitude

            for cand in candidates {
                if !cand.fuzzyEligible || (!cand.fromUser && alphaCount < 6) {
                    continue
                }
                let candChars = cand.lowerScalars
                let maxLen = max(wordChars.count, candChars.count)
                if maxLen == 0 { continue }

                let maxEdits: Int
                if cand.fromUser {
                    maxEdits = Int((Float(maxLen) * threshold).rounded(.up)) + 1
                } else {
                    maxEdits = Int(max((Float(maxLen) * 0.25).rounded(.down), 1.0))
                }
                if abs(wordChars.count - candChars.count) > maxEdits {
                    continue
                }

                // Non-user dev candidates require matching first ASCII phonetic letter or close Soundex
                // to prevent accidental collisions on unrelated words.
                let sameSdx = wordSoundex != zeroSdx && wordSoundex == cand.soundex
                if !cand.fromUser && !sameSdx && wordChars.first != candChars.first {
                    continue
                }

                guard let dist = osaDistance(wordChars, candChars, maxDist: maxEdits) else {
                    continue
                }
                if !cand.fromUser
                    && wordChars.last == asciiS
                    && candChars.last != asciiS
                    && dist == 1
                {
                    continue
                }

                let rawScore = Float(dist) / Float(maxLen)
                if !cand.fromUser && rawScore > 0.30 {
                    continue
                }
                let weighted = sameSdx ? rawScore * 0.55 : rawScore
                let limit = cand.fromUser ? threshold : min(threshold, 0.22)
                if weighted < limit && weighted < bestScore {
                    bestScore = weighted
                    best = cand.written
                }
            }

            if let replacement = best {
                out += pre
                out += replacement
                out += suf
            } else {
                out += tok
            }
        }
        return out
    }

    private static func tokenizeWithWhitespace(_ text: String) -> [(ws: String, tok: String)] {
        let scalars = text.unicodeScalars
        var out: [(String, String)] = []
        var pos = scalars.startIndex
        let end = scalars.endIndex

        while pos < end {
            let wsStart = pos
            while pos < end && scalars[pos].properties.isWhitespace {
                pos = scalars.index(after: pos)
            }
            let tokStart = pos
            while pos < end && !scalars[pos].properties.isWhitespace {
                pos = scalars.index(after: pos)
            }
            if tokStart < pos || wsStart < tokStart {
                out.append((String(scalars[wsStart..<tokStart]), String(scalars[tokStart..<pos])))
            }
        }
        return out
    }

    private static func isAlphanumeric(_ scalar: Unicode.Scalar) -> Bool {
        scalar.properties.isAlphabetic || scalar.properties.numericType != nil
    }

    private static func extractPunctuation(_ word: String) -> (pre: String, core: String, suf: String) {
        let scalars = word.unicodeScalars
        guard let start = scalars.firstIndex(where: isAlphanumeric) else {
            return (word, "", "")
        }
        guard let lastIdx = scalars.lastIndex(where: isAlphanumeric) else {
            return (word, "", "")
        }
        let end = scalars.index(after: lastIdx)
        return (
            String(scalars[scalars.startIndex..<start]),
            String(scalars[start..<end]),
            String(scalars[end..<scalars.endIndex])
        )
    }

    @inline(__always)
    private static func asciiUpper(_ b: UInt8) -> UInt8 {
        (0x61...0x7A).contains(b) ? (b - 32) : b
    }

    @inline(__always)
    private static func soundexDigit(_ b: UInt8) -> UInt8 {
        switch asciiUpper(b) {
        case 0x42, 0x46, 0x50, 0x56: // B, F, P, V
            return 0x31 // '1'
        case 0x43, 0x47, 0x4A, 0x4B, 0x51, 0x53, 0x58, 0x5A: // C, G, J, K, Q, S, X, Z
            return 0x32 // '2'
        case 0x44, 0x54: // D, T
            return 0x33 // '3'
        case 0x4C: // L
            return 0x34 // '4'
        case 0x4D, 0x4E: // M, N
            return 0x35 // '5'
        case 0x52: // R
            return 0x36 // '6'
        default:
            return 0x30 // '0'
        }
    }

    private static func osaDistance(
        _ a: [Unicode.Scalar],
        _ b: [Unicode.Scalar],
        maxDist: Int
    ) -> Int? {
        let m = a.count
        let n = b.count
        if abs(m - n) > maxDist {
            return nil
        }
        if m == 0 {
            return n <= maxDist ? n : nil
        }
        if n == 0 {
            return m <= maxDist ? m : nil
        }
        var prev2 = Array(repeating: 0, count: n + 1)
        var prev1 = Array(0...n)
        var curr = Array(repeating: 0, count: n + 1)

        for i in 1...m {
            curr[0] = i
            for j in 1...n {
                let cost = (a[i - 1] == b[j - 1]) ? 0 : 1
                var v = min(prev1[j] + 1, curr[j - 1] + 1, prev1[j - 1] + cost)
                if i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1] {
                    v = min(v, prev2[j - 2] + 1)
                }
                curr[j] = v
            }
            swap(&prev2, &prev1)
            swap(&prev1, &curr)
        }
        return prev1[n] <= maxDist ? prev1[n] : nil
    }
}
