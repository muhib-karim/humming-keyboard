//! Developer vocabulary & fuzzy phonetic matcher.
//!
//! Combines multi-word spoken phrase fusion (e.g. `"git hub"` -> `"GitHub"`,
//! `"cube cuddle"` -> `"kubectl"`), a curated developer vocabulary pack,
//! and indexed Soundex + Damerau-Levenshtein matching (accelerated via `humming_core_fast::autocorrect`,
//! with strict stop-word, short-word, and plural-inflection safeguards so everyday speech stays untouched).

use crate::cleanup::DictionaryEntry;
use humming_core_fast::autocorrect::damerau_levenshtein as fast_damerau_levenshtein;
use std::collections::{HashMap, HashSet};
use std::sync::OnceLock;

/// Curated spoken multi-word -> compound developer token rules.
/// Matched longest-first at whole-word boundaries before fuzzy word-level correction.
pub const DEV_PHRASE_RULES: &[(&str, &str)] = &[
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
];

/// Curated canonical developer & AI vocabulary pack.
/// Fuzzy matching only triggers against distinctive terms (`alpha_len >= 7`) unless exact-cased,
/// and never overwrites everyday English stop words or common short homophones.
pub const DEV_VOCAB_PACK: &[&str] = &[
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
];

fn ambiguous_common_english() -> &'static HashSet<&'static str> {
    static SET: OnceLock<HashSet<&'static str>> = OnceLock::new();
    SET.get_or_init(|| {
        [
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
        .into_iter()
        .collect()
    })
}

struct DevCandidate {
    written: &'static str,
    lower: String,
    char_len: usize,
    first_char: Option<char>,
    last_char: Option<char>,
    soundex: [u8; 4],
}

struct StaticDevIndex {
    exact: HashMap<String, &'static str>,
    candidates: Vec<DevCandidate>,
    by_soundex: HashMap<[u8; 4], Vec<usize>>,
    by_first_char: HashMap<char, Vec<usize>>,
}

fn static_dev_index() -> &'static StaticDevIndex {
    static INDEX: OnceLock<StaticDevIndex> = OnceLock::new();
    INDEX.get_or_init(|| {
        let stop = ambiguous_common_english();
        let mut exact = HashMap::new();
        let mut candidates = Vec::new();
        let mut by_soundex: HashMap<[u8; 4], Vec<usize>> = HashMap::new();
        let mut by_first_char: HashMap<char, Vec<usize>> = HashMap::new();
        let mut seen = HashSet::new();

        for &term in DEV_VOCAB_PACK {
            let lower = term.to_lowercase();
            let alpha_len = lower.chars().filter(|c| c.is_alphabetic()).count();
            if lower.contains(' ') || alpha_len < 4 || stop.contains(lower.as_str()) {
                continue;
            }
            if !seen.insert(lower.clone()) {
                continue;
            }
            exact.insert(lower.clone(), term);
            // Short 4..=6 char built-in dev tokens normalize on exact lowercase match only;
            // fuzzy spelling correction is restricted to distinctive >= 7 char technical identifiers.
            if alpha_len < 7 {
                continue;
            }
            let sdx = soundex_code(&lower);
            let first_char = lower.chars().next();
            let last_char = lower.chars().last();
            let char_len = lower.chars().count();
            let idx = candidates.len();
            candidates.push(DevCandidate {
                written: term,
                lower,
                char_len,
                first_char,
                last_char,
                soundex: sdx,
            });
            if sdx != [0; 4] {
                by_soundex.entry(sdx).or_default().push(idx);
            }
            if let Some(fc) = first_char {
                by_first_char.entry(fc).or_default().push(idx);
            }
        }

        StaticDevIndex {
            exact,
            candidates,
            by_soundex,
            by_first_char,
        }
    })
}

/// Normalizes common ASCII/English spoken dev phrases + optional user dictionary +
/// fuzzy phonetic word matching (indexed Soundex + Damerau-Levenshtein).
pub fn apply_vocab(
    text: &str,
    user_entries: &[DictionaryEntry],
    dev_pack: bool,
    fuzzy_threshold: f32,
) -> String {
    apply_vocab_filtered(text, user_entries, dev_pack, fuzzy_threshold, &[])
}

/// Applies phrase fusion and fuzzy word matching while skipping any built-in dev entries
/// listed in `excluded_lowercase` (used so per-app scoped user overrides stay scoped).
pub fn apply_vocab_filtered(
    text: &str,
    user_entries: &[DictionaryEntry],
    dev_pack: bool,
    fuzzy_threshold: f32,
    excluded_lowercase: &[&str],
) -> String {
    if text.trim().is_empty() {
        return text.to_string();
    }

    let after_phrases = if dev_pack {
        apply_phrase_rules(text, DEV_PHRASE_RULES, excluded_lowercase)
    } else {
        text.to_string()
    };

    let (user_exact, user_candidates) = build_user_candidates(user_entries);
    if (!dev_pack && user_candidates.is_empty()) || fuzzy_threshold <= 0.0 {
        return after_phrases;
    }
    let excluded: HashSet<&str> = excluded_lowercase.iter().copied().collect();
    apply_fuzzy_words(
        &after_phrases,
        &user_exact,
        &user_candidates,
        dev_pack,
        &excluded,
        fuzzy_threshold.clamp(0.0, 0.5),
    )
}

struct UserCandidate<'a> {
    written: &'a str,
    lower: String,
    char_len: usize,
    soundex: [u8; 4],
}

fn build_user_candidates<'a>(
    user_entries: &'a [DictionaryEntry],
) -> (HashMap<String, &'a str>, Vec<UserCandidate<'a>>) {
    let mut exact = HashMap::new();
    let mut out = Vec::new();
    for entry in user_entries {
        let w = entry.written.trim();
        if w.is_empty() || w.contains(char::is_whitespace) || w.contains('{') || w.contains('}') {
            continue;
        }
        let lower = w.to_lowercase();
        let alpha_len = lower.chars().filter(|c| c.is_alphabetic()).count();
        if alpha_len < 4 {
            continue;
        }
        if !exact.contains_key(&lower) {
            exact.insert(lower.clone(), w);
            out.push(UserCandidate {
                written: w,
                soundex: soundex_code(&lower),
                char_len: lower.chars().count(),
                lower,
            });
        }
    }
    (exact, out)
}

fn apply_phrase_rules(
    text: &str,
    rules: &[(&str, &str)],
    excluded_lowercase: &[&str],
) -> String {
    let tokens = tokenize_with_ws(text);
    if tokens.is_empty() {
        return text.to_string();
    }
    let excluded: HashSet<&str> = excluded_lowercase.iter().copied().collect();

    let mut parsed: Vec<(&str, &str, String, &str)> = Vec::with_capacity(tokens.len());
    for &(ws, tok) in &tokens {
        let (pre, suf) = extract_punctuation(tok);
        let core_end = tok.len().saturating_sub(suf.len());
        let core = if pre.len() <= core_end {
            &tok[pre.len()..core_end]
        } else {
            ""
        };
        parsed.push((ws, pre, core.to_lowercase(), suf));
    }

    let mut out = String::with_capacity(text.len() + 16);
    let mut i = 0;
    while i < tokens.len() {
        let mut matched: Option<(usize, &str, &str)> = None;
        for &(spoken, written) in rules {
            if excluded.contains(spoken) || excluded.contains(written.to_lowercase().as_str()) {
                continue;
            }
            let parts: Vec<&str> = spoken.split_whitespace().collect();
            let k = parts.len();
            if i + k > tokens.len() {
                continue;
            }
            let ok = (0..k).all(|j| {
                let (_, pre, ref core, suf) = parsed[i + j];
                if j == 0 && !suf.is_empty() {
                    return false;
                }
                if j > 0 && j + 1 < k && (!pre.is_empty() || !suf.is_empty()) {
                    return false;
                }
                if j + 1 == k && !pre.is_empty() {
                    return false;
                }
                core == parts[j]
            });
            if ok {
                matched = Some((k, written, parsed[i + k - 1].3));
                break;
            }
        }
        if let Some((k, written, end_suf)) = matched {
            out.push_str(tokens[i].0);
            out.push_str(parsed[i].1);
            out.push_str(written);
            out.push_str(end_suf);
            i += k;
        } else {
            out.push_str(tokens[i].0);
            out.push_str(tokens[i].1);
            i += 1;
        }
    }
    out
}

fn score_dev_candidate<'a>(
    core_lower: &str,
    word_chars: &[char],
    word_soundex: [u8; 4],
    cand: &DevCandidate,
    same_sdx: bool,
    threshold: f32,
    best_score: &mut f32,
    best: &mut Option<&'a str>,
) {
    let max_len = word_chars.len().max(cand.char_len);
    if max_len == 0 {
        return;
    }
    let max_edits = ((max_len as f32) * 0.25).floor().max(1.0) as usize;
    if word_chars.len().abs_diff(cand.char_len) > max_edits {
        return;
    }
    if !same_sdx && word_chars.first().copied() != cand.first_char {
        return;
    }
    let dist = osa_distance(core_lower, word_chars, &cand.lower);
    if dist > max_edits {
        return;
    }
    if word_chars.last().copied() == Some('s') && cand.last_char != Some('s') && dist == 1 {
        return;
    }
    let raw_score = (dist as f32) / (max_len as f32);
    if raw_score > 0.30 {
        return;
    }
    let is_sdx = same_sdx && word_soundex != [0; 4];
    let weighted = if is_sdx { raw_score * 0.55 } else { raw_score };
    let limit = threshold.min(0.22);
    if weighted < limit && weighted < *best_score {
        *best_score = weighted;
        *best = Some(cand.written);
    }
}

fn apply_fuzzy_words(
    text: &str,
    user_exact: &HashMap<String, &str>,
    user_candidates: &[UserCandidate<'_>],
    dev_pack: bool,
    excluded: &HashSet<&str>,
    threshold: f32,
) -> String {
    let stop = ambiguous_common_english();
    let dev_idx = if dev_pack { Some(static_dev_index()) } else { None };
    let mut out = String::with_capacity(text.len() + 16);
    let mut cur = 0;

    for (ws, tok) in tokenize_with_ws(text) {
        out.push_str(ws);
        cur += ws.len();
        let (pre, suf) = extract_punctuation(tok);
        let core_end = tok.len().saturating_sub(suf.len());
        let core = if pre.len() <= core_end {
            &tok[pre.len()..core_end]
        } else {
            ""
        };
        let core_lower = core.to_lowercase();
        let alpha_count = core_lower.chars().filter(|c| c.is_alphabetic()).count();

        if alpha_count < 4 || stop.contains(core_lower.as_str()) {
            out.push_str(tok);
            cur += tok.len();
            continue;
        }

        // Exact lower match preserves canonical developer/user casing directly in O(1).
        if let Some(&written) = user_exact.get(&core_lower).or_else(|| {
            dev_idx.and_then(|idx| {
                if excluded.contains(core_lower.as_str()) {
                    None
                } else {
                    idx.exact.get(&core_lower)
                }
            })
        }) {
            out.push_str(pre);
            out.push_str(written);
            out.push_str(suf);
            cur += tok.len();
            continue;
        }

        let word_soundex = soundex_code(&core_lower);
        let word_chars: Vec<char> = core_lower.chars().collect();
        let mut best: Option<&str> = None;
        let mut best_score = f32::MAX;

        for cand in user_candidates {
            let max_len = word_chars.len().max(cand.char_len);
            if max_len == 0 {
                continue;
            }
            let max_edits = ((max_len as f32) * threshold).ceil() as usize + 1;
            if word_chars.len().abs_diff(cand.char_len) > max_edits {
                continue;
            }
            let dist = osa_distance(&core_lower, &word_chars, &cand.lower);
            if dist > max_edits {
                continue;
            }
            let same_sdx = word_soundex != [0; 4] && word_soundex == cand.soundex;
            let raw_score = (dist as f32) / (max_len as f32);
            let weighted = if same_sdx { raw_score * 0.55 } else { raw_score };
            if weighted < threshold && weighted < best_score {
                best_score = weighted;
                best = Some(cand.written);
            }
        }

        if let Some(idx) = dev_idx {
            if alpha_count >= 6 {
                if word_soundex != [0; 4] {
                    if let Some(bucket) = idx.by_soundex.get(&word_soundex) {
                        for &ci in bucket {
                            let cand = &idx.candidates[ci];
                            if excluded.contains(cand.lower.as_str()) || user_exact.contains_key(&cand.lower) {
                                continue;
                            }
                            score_dev_candidate(
                                &core_lower,
                                &word_chars,
                                word_soundex,
                                cand,
                                true,
                                threshold,
                                &mut best_score,
                                &mut best,
                            );
                        }
                    }
                }
                if let Some(fc) = word_chars.first() {
                    if let Some(bucket) = idx.by_first_char.get(fc) {
                        for &ci in bucket {
                            let cand = &idx.candidates[ci];
                            if (word_soundex != [0; 4] && cand.soundex == word_soundex)
                                || excluded.contains(cand.lower.as_str())
                                || user_exact.contains_key(&cand.lower)
                            {
                                continue;
                            }
                            score_dev_candidate(
                                &core_lower,
                                &word_chars,
                                word_soundex,
                                cand,
                                false,
                                threshold,
                                &mut best_score,
                                &mut best,
                            );
                        }
                    }
                }
            }
        }

        if let Some(replacement) = best {
            out.push_str(pre);
            out.push_str(replacement);
            out.push_str(suf);
        } else {
            out.push_str(&text[cur..cur + tok.len()]);
        }
        cur += tok.len();
    }
    out
}

fn osa_distance(a_lower: &str, a_chars: &[char], b_lower: &str) -> usize {
    if a_lower.is_ascii() && b_lower.is_ascii() {
        return fast_damerau_levenshtein(a_lower, b_lower) as usize;
    }
    let b_chars: Vec<char> = b_lower.chars().collect();
    let m = a_chars.len();
    let n = b_chars.len();
    if m == 0 {
        return n;
    }
    if n == 0 {
        return m;
    }
    let mut prev2 = vec![0usize; n + 1];
    let mut prev1: Vec<usize> = (0..=n).collect();
    let mut curr = vec![0usize; n + 1];
    for i in 1..=m {
        curr[0] = i;
        for j in 1..=n {
            let cost = usize::from(a_chars[i - 1] != b_chars[j - 1]);
            let mut v = (prev1[j] + 1).min(curr[j - 1] + 1).min(prev1[j - 1] + cost);
            if i > 1 && j > 1 && a_chars[i - 1] == b_chars[j - 2] && a_chars[i - 2] == b_chars[j - 1] {
                v = v.min(prev2[j - 2] + 1);
            }
            curr[j] = v;
        }
        prev2.copy_from_slice(&prev1);
        prev1.copy_from_slice(&curr);
    }
    prev1[n]
}

fn tokenize_with_ws(text: &str) -> Vec<(&str, &str)> {
    let mut out = Vec::new();
    let mut pos = 0;
    while pos < text.len() {
        let ws_start = pos;
        while pos < text.len() && text[pos..].chars().next().is_some_and(char::is_whitespace) {
            pos += text[pos..].chars().next().map_or(1, char::len_utf8);
        }
        let tok_start = pos;
        while pos < text.len() && !text[pos..].chars().next().is_some_and(char::is_whitespace) {
            pos += text[pos..].chars().next().map_or(1, char::len_utf8);
        }
        if tok_start < pos || ws_start < tok_start {
            out.push((&text[ws_start..tok_start], &text[tok_start..pos]));
        }
    }
    out
}

fn extract_punctuation(word: &str) -> (&str, &str) {
    let Some(start) = word
        .char_indices()
        .find(|(_, c)| c.is_alphanumeric())
        .map(|(i, _)| i)
    else {
        return (word, "");
    };
    let end = word
        .char_indices()
        .rev()
        .find(|(_, c)| c.is_alphanumeric())
        .map(|(i, c)| i + c.len_utf8())
        .unwrap_or(start);
    (&word[..start], &word[end..])
}

/// Pure ASCII Soundex encoding returning 4 bytes (all zero if empty/non-ASCII).
pub fn soundex_code(word: &str) -> [u8; 4] {
    let mut letters = word.bytes().filter(|b| b.is_ascii_alphabetic());
    let Some(first) = letters.next() else {
        return [0; 4];
    };
    let mut out = [b'0'; 4];
    out[0] = first.to_ascii_uppercase();
    let mut idx = 1;
    let mut prev = soundex_digit(first);

    for b in letters {
        if idx >= 4 {
            break;
        }
        let d = soundex_digit(b);
        if d != b'0' && d != prev {
            out[idx] = d;
            idx += 1;
        }
        if !matches!(b.to_ascii_uppercase(), b'H' | b'W') {
            prev = d;
        }
    }
    out
}

fn soundex_digit(b: u8) -> u8 {
    match b.to_ascii_uppercase() {
        b'B' | b'F' | b'P' | b'V' => b'1',
        b'C' | b'G' | b'J' | b'K' | b'Q' | b'S' | b'X' | b'Z' => b'2',
        b'D' | b'T' => b'3',
        b'L' => b'4',
        b'M' | b'N' => b'5',
        b'R' => b'6',
        _ => b'0',
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn soundex_handles_empty_unicode_and_phonetics() {
        assert_eq!(soundex_code(""), [0; 4]);
        assert_eq!(soundex_code("😀"), [0; 4]);
        assert_eq!(soundex_code("Kubernetes"), soundex_code("Kuberneties"));
        assert_eq!(soundex_code("TypeScript"), soundex_code("Typescrypt"));
    }

    #[test]
    fn phrase_fusion_handles_compound_dev_speech() {
        let out = apply_vocab(
            "push git hub changes via cube cuddle to post gres",
            &[],
            true,
            0.25,
        );
        assert_eq!(out, "push GitHub changes via kubectl to PostgreSQL");
    }

    #[test]
    fn fuzzy_vocab_fixes_misheard_terms_and_transpositions() {
        let entries = vec![DictionaryEntry {
            spoken: String::new(),
            written: "Anthropic".into(),
        }];
        let out = apply_vocab("Using (kuberneties) and anthropik!", &entries, true, 0.25);
        assert_eq!(out, "Using (Kubernetes) and Anthropic!");
        assert_eq!(
            apply_vocab("Deploy Kuberentes with Typescirpt and PostrgeSQL", &[], true, 0.25),
            "Deploy Kubernetes with TypeScript and PostgreSQL"
        );
    }

    #[test]
    fn common_english_words_are_never_corrupted() {
        let prose = "The doctor said the four rustic houses held swift flasks and transformed metal cargo near the helm.";
        assert_eq!(apply_vocab(prose, &[], true, 0.25), prose);
    }

    #[test]
    fn multibyte_emoji_and_cjk_punctuation_never_panic() {
        let entries = vec![DictionaryEntry {
            spoken: String::new(),
            written: "Humming".into(),
        }];
        assert_eq!(apply_vocab("「huming」😀", &entries, true, 0.25), "「Humming」😀");
    }

    #[test]
    fn plural_english_and_oauth2_phrases_stay_exact() {
        let line = "Launch the containers using Docker Compose and inspect the health check.";
        assert_eq!(apply_vocab(line, &[], true, 0.25), line);
        assert_eq!(
            apply_vocab("Authenticate using an OAuth 2 bearer token", &[], true, 0.25),
            "Authenticate using an OAuth2 bearer token"
        );
    }

    #[test]
    fn shared_dev_vocab_vectors() {
        #[derive(serde::Deserialize)]
        struct VecRow {
            input: String,
            expected: String,
            #[serde(default)]
            custom: Vec<String>,
        }
        let raw = include_str!("../testdata/dev_vocab_vectors.json");
        let rows: Vec<VecRow> = serde_json::from_str(raw).unwrap();
        assert!(rows.len() >= 20);
        for row in rows {
            let entries: Vec<DictionaryEntry> = row
                .custom
                .into_iter()
                .map(|w| DictionaryEntry {
                    spoken: String::new(),
                    written: w,
                })
                .collect();
            let got = apply_vocab(&row.input, &entries, true, 0.25);
            assert_eq!(got, row.expected, "vocab vector mismatch for {:?}", row.input);
        }
    }
}
