//! Developer vocabulary & fuzzy phonetic matcher.
//!
//! Combines multi-word spoken phrase fusion (e.g. `"git hub"` -> `"GitHub"`,
//! `"cube cuddle"` -> `"kubectl"`), a curated ~140-term developer vocabulary pack,
//! and bounded Soundex + weighted Levenshtein matching (adapted from SONU's custom-word
//! matcher with strict stop-word and short-word safeguards so everyday speech stays untouched).

use crate::cleanup::DictionaryEntry;
use std::collections::HashSet;
use std::sync::OnceLock;

/// Curated spoken multi-word -> compound developer token rules.
/// Matched longest-first at whole-word boundaries before fuzzy word-level correction.
pub const DEV_PHRASE_RULES: &[(&str, &str)] = &[
    ("visual studio code", "VS Code"),
    ("tailwind c s s", "Tailwind CSS"),
    ("tailwind css", "Tailwind CSS"),
    ("hugging face", "Hugging Face"),
    ("web assembly", "WebAssembly"),
    ("sherpa o n n x", "sherpa-onnx"),
    ("sherpa onnx", "sherpa-onnx"),
    ("parakeet t d t", "Parakeet TDT"),
    ("whisper c p p", "whisper.cpp"),
    ("cube cuddle", "kubectl"),
    ("kube cuddle", "kubectl"),
    ("kube control", "kubectl"),
    ("type script", "TypeScript"),
    ("java script", "JavaScript"),
    ("post gres", "PostgreSQL"),
    ("post gress", "PostgreSQL"),
    ("post gre s q l", "PostgreSQL"),
    ("my s q l", "MySQL"),
    ("my sequel", "MySQL"),
    ("s q lite", "SQLite"),
    ("sequel lite", "SQLite"),
    ("graph q l", "GraphQL"),
    ("json rpc", "JSON-RPC"),
    ("fast a p i", "FastAPI"),
    ("tensor flow", "TensorFlow"),
    ("pie torch", "PyTorch"),
    ("p y torch", "PyTorch"),
    ("open a i", "OpenAI"),
    ("oauth 2", "OAuth2"),
    ("o auth 2", "OAuth2"),
    ("o auth two", "OAuth2"),
    ("chat g p t", "ChatGPT"),
    ("web socket", "WebSocket"),
    ("web sockets", "WebSockets"),
    ("terra form", "Terraform"),
    ("tail wind", "Tailwind"),
    ("cloud flare", "Cloudflare"),
    ("s u p a base", "Supabase"),
    ("super base", "Supabase"),
    ("git hub", "GitHub"),
    ("git lab", "GitLab"),
    ("bit bucket", "Bitbucket"),
    ("next j s", "Next.js"),
    ("node j s", "Node.js"),
    ("p y o 3", "PyO3"),
    ("pie o 3", "PyO3"),
    ("c i c d", "CI/CD"),
    ("dot env", ".env"),
    ("humming keyboard", "Humming Keyboard"),
];

/// Curated canonical developer & AI vocabulary pack (~140 terms).
/// Fuzzy matching only triggers against distinctive terms (`alpha_len >= 5`) unless exact-cased,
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
    "Node.js",
    "Deno",
    "rustc",
    "clippy",
    "rustfmt",
    "maturin",
    "PyO3",
    "pytest",
    "Gradle",
    "CMake",
    "Bazel",
    "Webpack",
    "Vite",
    "esbuild",
    "Rollup",
    "Turborepo",
    "pnpm",
    // Frameworks & desktop/mobile stacks
    "Tauri",
    "Next.js",
    "Svelte",
    "Tailwind",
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
    // AI, speech & ML stack
    "PyTorch",
    "TensorFlow",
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
    // Cloud, Infra, DevOps & K8s
    "Kubernetes",
    "kubectl",
    "Terraform",
    "Pulumi",
    "Docker",
    "Podman",
    "Cloudflare",
    "Vercel",
    "Supabase",
    "Postgres",
    "PostgreSQL",
    "SQLite",
    "MySQL",
    "Redis",
    "Kafka",
    "RabbitMQ",
    "Prometheus",
    "Grafana",
    "OpenTelemetry",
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
    "JSONL",
    "YAML",
    "TOML",
    "OAuth",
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

/// Normalizes common ASCII/English spoken dev phrases + optional user dictionary +
/// fuzzy phonetic word matching (bounded Levenshtein + Soundex).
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

    let candidates = build_candidates(user_entries, dev_pack, excluded_lowercase);
    if candidates.is_empty() || fuzzy_threshold <= 0.0 {
        return after_phrases;
    }
    apply_fuzzy_words(&after_phrases, &candidates, fuzzy_threshold.clamp(0.0, 0.5))
}

#[derive(Clone)]
struct VocabCandidate<'a> {
    written: &'a str,
    lower: String,
    soundex: [u8; 4],
    from_user: bool,
    fuzzy_eligible: bool,
}

fn build_candidates<'a>(
    user_entries: &'a [DictionaryEntry],
    dev_pack: bool,
    excluded_lowercase: &[&str],
) -> Vec<VocabCandidate<'a>> {
    let excluded: HashSet<&str> = excluded_lowercase.iter().copied().collect();
    let mut out = Vec::new();
    let mut seen = HashSet::new();

    for entry in user_entries {
        let w = entry.written.trim();
        if w.is_empty() || w.contains(char::is_whitespace) {
            continue;
        }
        let lower = w.to_lowercase();
        let alpha_len = lower.chars().filter(|c| c.is_alphabetic()).count();
        if alpha_len < 4 {
            continue;
        }
        if seen.insert(lower.clone()) {
            out.push(VocabCandidate {
                written: w,
                soundex: soundex_code(&lower),
                lower,
                from_user: true,
                fuzzy_eligible: true,
            });
        }
    }

    if dev_pack {
        let stop = ambiguous_common_english();
        for &term in DEV_VOCAB_PACK {
            let lower = term.to_lowercase();
            let alpha_len = lower.chars().filter(|c| c.is_alphabetic()).count();
            // Short 4..=6 char built-in dev tokens normalize on exact lowercase match only;
            // fuzzy spelling correction is restricted to distinctive >= 7 char technical identifiers.
            if lower.contains(' ')
                || alpha_len < 4
                || stop.contains(lower.as_str())
                || excluded.contains(lower.as_str())
            {
                continue;
            }
            if seen.insert(lower.clone()) {
                out.push(VocabCandidate {
                    written: term,
                    soundex: soundex_code(&lower),
                    lower,
                    from_user: false,
                    fuzzy_eligible: alpha_len >= 7,
                });
            }
        }
    }
    out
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

fn apply_fuzzy_words(text: &str, candidates: &[VocabCandidate<'_>], threshold: f32) -> String {
    let stop = ambiguous_common_english();
    let mut out = String::with_capacity(text.len() + 16);
    let mut dp = Vec::new();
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

        // Exact lower match preserves canonical developer/user casing directly.
        if let Some(exact) = candidates.iter().find(|c| c.lower == core_lower) {
            out.push_str(pre);
            out.push_str(exact.written);
            out.push_str(suf);
            cur += tok.len();
            continue;
        }

        // Guard built-in dev fuzzy matching more tightly than explicit user entries.
        let word_soundex = soundex_code(&core_lower);
        let word_chars: Vec<char> = core_lower.chars().collect();
        let mut best: Option<&str> = None;
        let mut best_score = f32::MAX;

        for cand in candidates {
            if !cand.fuzzy_eligible || (!cand.from_user && alpha_count < 6) {
                continue;
            }
            let cand_chars: Vec<char> = cand.lower.chars().collect();
            let max_len = word_chars.len().max(cand_chars.len());
            if max_len == 0 {
                continue;
            }
            let max_edits = if cand.from_user {
                ((max_len as f32) * threshold).ceil() as usize + 1
            } else {
                ((max_len as f32) * 0.25).floor().max(1.0) as usize
            };
            if word_chars.len().abs_diff(cand_chars.len()) > max_edits {
                continue;
            }
            // Non-user dev candidates require matching first ASCII phonetic letter or close Soundex
            // to prevent accidental collisions on unrelated words.
            let same_sdx = word_soundex != [0; 4] && word_soundex == cand.soundex;
            if !cand.from_user && !same_sdx && word_chars.first() != cand_chars.first() {
                continue;
            }
            let Some(dist) = levenshtein_bounded(&word_chars, &cand_chars, max_edits, &mut dp)
            else {
                continue;
            };
            if !cand.from_user
                && word_chars.last() == Some(&'s')
                && cand_chars.last() != Some(&'s')
                && dist == 1
            {
                continue;
            }
            let raw_score = (dist as f32) / (max_len as f32);
            if !cand.from_user && raw_score > 0.30 {
                continue;
            }
            let weighted = if same_sdx { raw_score * 0.55 } else { raw_score };
            let limit = if cand.from_user {
                threshold
            } else {
                threshold.min(0.22)
            };
            if weighted < limit && weighted < best_score {
                best_score = weighted;
                best = Some(cand.written);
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

fn levenshtein_bounded(
    a: &[char],
    b: &[char],
    max_dist: usize,
    dp: &mut Vec<usize>,
) -> Option<usize> {
    if a.len().abs_diff(b.len()) > max_dist {
        return None;
    }
    let m = b.len();
    dp.clear();
    dp.extend(0..=m);

    for (i, &ac) in a.iter().enumerate() {
        let mut prev = dp[0];
        dp[0] = i + 1;
        let mut row_min = dp[0];
        for (j, &bc) in b.iter().enumerate() {
            let cur = dp[j + 1];
            let cost = usize::from(ac != bc);
            dp[j + 1] = (prev + cost).min(dp[j] + 1).min(cur + 1);
            row_min = row_min.min(dp[j + 1]);
            prev = cur;
        }
        if row_min > max_dist {
            return None;
        }
    }
    (dp[m] <= max_dist).then_some(dp[m])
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
    fn fuzzy_vocab_fixes_misheard_terms_and_preserves_punctuation() {
        let entries = vec![DictionaryEntry {
            spoken: String::new(),
            written: "Anthropic".into(),
        }];
        let out = apply_vocab("Using (kuberneties) and anthropik!", &entries, true, 0.25);
        assert_eq!(out, "Using (Kubernetes) and Anthropic!");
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
}
