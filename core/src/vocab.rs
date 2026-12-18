//! Developer vocabulary & fuzzy phonetic matcher.

use crate::cleanup::DictionaryEntry;
use humming_core_fast::autocorrect::damerau_levenshtein as fast_damerau_levenshtein;
use std::collections::{HashMap, HashSet};
use std::sync::OnceLock;

/// Curated spoken multi-word -> compound developer token rules (82 entries, longest-first).
pub const DEV_PHRASE_RULES: &[(&str, &str)] = &[
    ("visual studio code", "VS Code"), ("sherpa o n n x", "sherpa-onnx"), ("tailwind c s s", "Tailwind CSS"), ("post gre s q l", "PostgreSQL"),
    ("post res q l", "PostgreSQL"), ("right-ahead logging", "write-ahead logging"), ("right ahead logging", "write-ahead logging"), ("rightite ahead logging", "write-ahead logging"),
    ("git hub actions", "GitHub Actions"), ("github actions", "GitHub Actions"), ("sherpa on x", "sherpa-onnx"), ("parakeet t d t", "Parakeet TDT"),
    ("whisper c p p", "whisper.cpp"), ("s u p a base", "Supabase"), ("o auth two", "OAuth2"), ("o auth 2", "OAuth2"),
    ("fast a p i", "FastAPI"), ("rest a p i", "REST API"), ("chat g p t", "ChatGPT"), ("web r t c", "WebRTC"),
    ("web g p u", "WebGPU"), ("g r p c", "gRPC"), ("c i c d", "CI/CD"), ("tailwind css", "Tailwind CSS"),
    ("hugging face", "Hugging Face"), ("web assembly", "WebAssembly"), ("sherpa onnx", "sherpa-onnx"), ("sherpa ang's", "sherpa-onnx"),
    ("sherpa anx", "sherpa-onnx"), ("sherput as", "sherpa-onnx"), ("docker compompose", "Docker Compose"), ("docker compose", "Docker Compose"),
    ("barrow checker", "borrow checker"), ("fatlink time", "fat link time"), ("cube cuddle", "kubectl"), ("kube cuddle", "kubectl"),
    ("kube control", "kubectl"), ("type script", "TypeScript"), ("java script", "JavaScript"), ("post gres", "PostgreSQL"),
    ("post gress", "PostgreSQL"), ("post resql", "PostgreSQL"), ("my s q l", "MySQL"), ("my sequel", "MySQL"),
    ("s q lite", "SQLite"), ("sequel lite", "SQLite"), ("graph q l", "GraphQL"), ("json rpc", "JSON-RPC"),
    ("json l", "JSONL"), ("tensor flow", "TensorFlow"), ("pie torch", "PyTorch"), ("p y torch", "PyTorch"),
    ("open a i", "OpenAI"), ("oauth 2", "OAuth2"), ("o auth", "OAuth"), ("web rtc", "WebRTC"),
    ("web gpu", "WebGPU"), ("web socket", "WebSocket"), ("web sockets", "WebSockets"), ("flloat sixteen", "float16"),
    ("float sixteen", "float16"), ("float 16", "float16"), ("float 32", "float32"), ("bfloat 16", "bfloat16"),
    ("proto buff", "Protobuf"), ("proto buf", "Protobuf"), ("terra form", "Terraform"), ("tail wind", "Tailwind"),
    ("cloud flare", "Cloudflare"), ("super base", "Supabase"), ("git hub", "GitHub"), ("git lab", "GitLab"),
    ("bit bucket", "Bitbucket"), ("next j s", "Next.js"), ("node j s", "Node.js"), ("p y o 3", "PyO3"),
    ("pie o 3", "PyO3"), ("m c p", "MCP"), ("dev ops", "DevOps"), ("sha 256", "SHA256"),
    ("dot env", ".env"), ("humming keyboard", "Humming Keyboard"),
];

/// Curated canonical developer & AI vocabulary pack (153 entries).
pub const DEV_VOCAB_PACK: &[&str] = &[
    "TypeScript", "JavaScript", "Python", "Kotlin", "Golang", "Cython", "WebAssembly", "Wasm", "Wasmtime", "Wasmer", "Node.js", "Deno", "rustc", "clippy",
    "rustfmt", "maturin", "PyO3", "PyPI", "pytest", "Gradle", "CMake", "Bazel", "Webpack", "Vite", "Vitest", "esbuild", "Rollup", "Turborepo",
    "Turbopack", "pnpm", "Tauri", "Next.js", "Svelte", "SvelteKit", "SolidJS", "HTMX", "Tailwind", "TailwindCSS", "FastAPI", "Django", "Axum", "Tokio",
    "Serde", "Jetpack", "FlorisBoard", "SwiftUI", "UIKit", "Ktor", "Zustand", "Prisma", "tRPC", "SQLAlchemy", "PyTorch", "TensorFlow", "TensorRT", "FlashAttention",
    "ONNX", "sherpa-onnx", "whisper.cpp", "Parakeet", "Moonshine", "LibriSpeech", "HuggingFace", "llama.cpp", "Ollama", "vLLM", "OpenAI", "Anthropic", "DeepSeek", "ChatGPT",
    "Mistral", "LangChain", "LangGraph", "Qdrant", "pgvector", "CUDA", "CoreML", "DirectML", "Vulkan", "NNAPI", "WebGPU", "WebGL", "WebRTC", "float16",
    "float32", "bfloat16", "GGUF", "Safetensors", "Deepgram", "LiveKit", "NumPy", "SciPy", "Polars", "Kubernetes", "kubectl", "Terraform", "Pulumi", "Docker",
    "Dockerfile", "Podman", "Cloudflare", "Vercel", "Supabase", "Postgres", "PostgreSQL", "SQLite", "MySQL", "DuckDB", "ClickHouse", "Redis", "Valkey", "Kafka",
    "RabbitMQ", "Prometheus", "Grafana", "OpenTelemetry", "Datadog", "PagerDuty", "Nginx", "Tailscale", "WireGuard", "GitHub", "GitLab", "Bitbucket", "Playwright", "gitleaks",
    "CodeQL", "Dependabot", "GraphQL", "gRPC", "Protobuf", "WebSocket", "OpenAPI", "JSONL", "YAML", "TOML", "OAuth", "OAuth2", "OIDC", "HMAC",
    "SHA-256", "Ed25519", "Minisign", "JSON-RPC", "dotenv", "localhost", "Asyncio", "Pydantic", "Uniffi", "Figma", "Twilio", "humming_core", "Humming",
];

const AMBIGUOUS_COMMON_ENGLISH: &str = "\
about after again against almost along already also always among another answer around asked based because become before began begin being below between better beyond black board books bring brown build built called cannot carry cause \
change check child class clean clear close clouds color comes common container containers could course cover create doctor doing drawn drink drive early earth eight either enough enter every falls false family faster feels field first floor focus \
force forms found frame front fully funny given gives going good grand great green ground group grown hands happy heard heart heavy hello helps hence higher holds homes horse hours house human hundred ideas image index \
inner input inside instead issue items joint judge keeps kinds known knows large later laugh layer learn least leave legal level light liked likes linux lists little local locks logic longer looks lower maker makes match \
maybe means meant metal might miles model money month mostly mother moved moves music named names needs never newly night noise north noted notes novel number occur often older opened order other ought outer owner pages \
paper parts party passed paths pause peace pedantic people piece place plain plans plant plays point power press price print prior prize proof proud prove pulls pulse quick quiet quite quote radio raise range rapid ratio reach \
react reads ready really reason recent record render reply report result return right river roads rooms rough round route rules rusty sadly saved scale scene scope score seems sense serve seven shall shape share sharp sheet \
shelf shell shift shine ships shirt shock shoes short shown shows sides sight signs since sixth sixty sized sizes skill sleep slide small smart smile smith smoke solid solve sorry sound south space spare speak speed \
spend spent split spoke sport staff stage stand start state stays steam steel steps stick still stock stone stood stops store storm story strip stuck study stuff style sugar super sweet swift table taken takes talks \
tasks taste taxes teach teams tears tells terms tests thank their theme there these thick thing think third those three threw throw tight times tired title today token tools topic tory total touch tough tower track \
trade train treat trees trend trial tried tries truck truly trust truth twice types under union units until upper urban usage users using usual valid value video views visit vital voice votes wages waits walks walls \
wants waste watch water waves weeks weird where which while white whole whose wider wishes woman women words works world worry worse worst worth would wound write wrong wrote years yield young youth";

struct Cand<'a> { written: &'a str, lower: String, char_len: usize, first_char: Option<char>, last_char: Option<char>, soundex: [u8; 4] }
struct PhraseRule { spoken: &'static str, parts: Vec<&'static str>, written: &'static str, written_lower: String }

struct StaticDevIndex {
    stop: HashSet<&'static str>,
    exact: HashMap<String, &'static str>,
    candidates: Vec<Cand<'static>>,
    by_soundex: HashMap<[u8; 4], Vec<usize>>,
    by_first_char: HashMap<char, Vec<usize>>,
    phrase_by_first: HashMap<&'static str, Vec<PhraseRule>>,
}

fn static_dev_index() -> &'static StaticDevIndex {
    static INDEX: OnceLock<StaticDevIndex> = OnceLock::new();
    INDEX.get_or_init(|| {
        let stop: HashSet<&'static str> = AMBIGUOUS_COMMON_ENGLISH.split_ascii_whitespace().collect();
        let (mut exact, mut candidates, mut seen) = (HashMap::new(), Vec::new(), HashSet::new());
        let (mut by_soundex, mut by_first_char): (HashMap<[u8; 4], Vec<usize>>, HashMap<char, Vec<usize>>) = (HashMap::new(), HashMap::new());
        for &term in DEV_VOCAB_PACK {
            let lower = term.to_lowercase();
            let alpha_len = lower.chars().filter(|c| c.is_alphabetic()).count();
            if lower.contains(' ') || alpha_len < 4 || stop.contains(lower.as_str()) || !seen.insert(lower.clone()) { continue; }
            exact.insert(lower.clone(), term);
            if alpha_len < 7 { continue; }
            let (soundex, first_char, last_char, char_len) = (soundex_code(&lower), lower.chars().next(), lower.chars().last(), lower.chars().count());
            let idx = candidates.len();
            candidates.push(Cand { written: term, lower, char_len, first_char, last_char, soundex });
            if soundex != [0; 4] { by_soundex.entry(soundex).or_default().push(idx); }
            if let Some(fc) = first_char { by_first_char.entry(fc).or_default().push(idx); }
        }
        let mut phrase_by_first: HashMap<&'static str, Vec<PhraseRule>> = HashMap::new();
        for &(spoken, written) in DEV_PHRASE_RULES {
            let parts: Vec<&'static str> = spoken.split_whitespace().collect();
            if let Some(&first) = parts.first() {
                phrase_by_first.entry(first).or_default().push(PhraseRule { spoken, parts, written, written_lower: written.to_lowercase() });
            }
        }
        for bucket in phrase_by_first.values_mut() { bucket.sort_by(|a, b| b.parts.len().cmp(&a.parts.len())); }
        StaticDevIndex { stop, exact, candidates, by_soundex, by_first_char, phrase_by_first }
    })
}

/// Normalizes common ASCII/English spoken dev phrases + optional user dictionary + fuzzy phonetic word matching.
pub fn apply_vocab(text: &str, user_entries: &[DictionaryEntry], dev_pack: bool, fuzzy_threshold: f32) -> String {
    apply_vocab_filtered(text, user_entries, dev_pack, fuzzy_threshold, &[])
}

/// Applies phrase fusion and fuzzy word matching while skipping any built-in dev entries in `excluded_lowercase`.
pub fn apply_vocab_filtered(
    text: &str, user_entries: &[DictionaryEntry], dev_pack: bool, fuzzy_threshold: f32, excluded_lowercase: &[&str],
) -> String {
    if text.trim().is_empty() { return text.to_string(); }
    let excluded = (!excluded_lowercase.is_empty()).then(|| excluded_lowercase.iter().copied().collect::<HashSet<&str>>());
    let after_phrases = if dev_pack { apply_phrase_rules(text, excluded.as_ref()) } else { text.to_string() };
    let (user_exact, user_candidates) = build_user_candidates(user_entries);
    if (!dev_pack && user_candidates.is_empty()) || fuzzy_threshold <= 0.0 { return after_phrases; }
    apply_fuzzy_words(&after_phrases, &user_exact, &user_candidates, dev_pack, excluded.as_ref(), fuzzy_threshold.clamp(0.0, 0.5))
}

#[inline]
fn is_excluded(excluded: Option<&HashSet<&str>>, key: &str) -> bool { excluded.is_some_and(|set| set.contains(key)) }

fn build_user_candidates<'a>(user_entries: &'a [DictionaryEntry]) -> (HashMap<String, &'a str>, Vec<Cand<'a>>) {
    let (mut exact, mut out) = (HashMap::new(), Vec::new());
    for entry in user_entries {
        let w = entry.written.trim();
        if w.is_empty() || w.contains(char::is_whitespace) || w.contains('{') || w.contains('}') { continue; }
        let lower = w.to_lowercase();
        if lower.chars().filter(|c| c.is_alphabetic()).count() < 4 || exact.contains_key(&lower) { continue; }
        exact.insert(lower.clone(), w);
        out.push(Cand {
            written: w, soundex: soundex_code(&lower), first_char: lower.chars().next(),
            last_char: lower.chars().last(), char_len: lower.chars().count(), lower,
        });
    }
    (exact, out)
}

fn apply_phrase_rules(text: &str, excluded: Option<&HashSet<&str>>) -> String {
    let tokens = tokenize_with_ws(text);
    if tokens.is_empty() { return text.to_string(); }
    let idx = static_dev_index();
    let parsed: Vec<(&str, String, &str)> = tokens.iter().map(|&(_, tok)| {
        let (pre, suf) = extract_punctuation(tok);
        let core_end = tok.len().saturating_sub(suf.len());
        (pre, (if pre.len() <= core_end { &tok[pre.len()..core_end] } else { "" }).to_lowercase(), suf)
    }).collect();

    let (mut out, mut i) = (String::with_capacity(text.len() + 16), 0);
    while i < tokens.len() {
        let mut matched: Option<(usize, &str, &str)> = None;
        if parsed[i].2.is_empty() {
            if let Some(rules) = idx.phrase_by_first.get(parsed[i].1.as_str()) {
                for rule in rules {
                    let k = rule.parts.len();
                    if i + k > tokens.len() || is_excluded(excluded, rule.spoken) || is_excluded(excluded, &rule.written_lower) { continue; }
                    let ok = (0..k).all(|j| {
                        let (pre, ref core, suf) = parsed[i + j];
                        !((j == 0 && !suf.is_empty()) || (j > 0 && j + 1 < k && (!pre.is_empty() || !suf.is_empty())) || (j + 1 == k && !pre.is_empty()))
                            && core == rule.parts[j]
                    });
                    if ok { matched = Some((k, rule.written, parsed[i + k - 1].2)); break; }
                }
            }
        }
        if let Some((k, written, end_suf)) = matched {
            out.push_str(tokens[i].0); out.push_str(parsed[i].0); out.push_str(written); out.push_str(end_suf); i += k;
        } else {
            out.push_str(tokens[i].0); out.push_str(tokens[i].1); i += 1;
        }
    }
    out
}

#[allow(clippy::too_many_arguments)]
fn score_cand<'a>(
    core_lower: &str, word_chars: &[char], word_soundex: [u8; 4], cand: &Cand<'a>,
    strict_dev: bool, same_sdx: bool, threshold: f32, best_score: &mut f32, best: &mut Option<&'a str>,
) {
    let max_len = word_chars.len().max(cand.char_len);
    if max_len == 0 { return; }
    let max_edits = if strict_dev { ((max_len as f32) * 0.25).floor().max(1.0) as usize } else { ((max_len as f32) * threshold).ceil() as usize + 1 };
    if word_chars.len().abs_diff(cand.char_len) > max_edits { return; }
    if strict_dev && !same_sdx && word_chars.first().copied() != cand.first_char { return; }
    let dist = osa_distance(core_lower, word_chars, &cand.lower);
    if dist > max_edits || (strict_dev && word_chars.last().copied() == Some('s') && cand.last_char != Some('s') && dist == 1) { return; }
    let raw_score = (dist as f32) / (max_len as f32);
    if strict_dev && raw_score > 0.30 { return; }
    let weighted = if same_sdx && word_soundex != [0; 4] { raw_score * 0.55 } else { raw_score };
    let limit = if strict_dev { threshold.min(0.22) } else { threshold };
    if weighted < limit && weighted < *best_score { *best_score = weighted; *best = Some(cand.written); }
}

fn apply_fuzzy_words(
    text: &str, user_exact: &HashMap<String, &str>, user_candidates: &[Cand<'_>],
    dev_pack: bool, excluded: Option<&HashSet<&str>>, threshold: f32,
) -> String {
    let idx = static_dev_index();
    let (mut out, mut cur) = (String::with_capacity(text.len() + 16), 0);
    for (ws, tok) in tokenize_with_ws(text) {
        out.push_str(ws); cur += ws.len();
        let (pre, suf) = extract_punctuation(tok);
        let core_end = tok.len().saturating_sub(suf.len());
        let core_lower = (if pre.len() <= core_end { &tok[pre.len()..core_end] } else { "" }).to_lowercase();
        let alpha_count = core_lower.chars().filter(|c| c.is_alphabetic()).count();
        if alpha_count < 4 || idx.stop.contains(core_lower.as_str()) {
            out.push_str(tok); cur += tok.len(); continue;
        }
        if let Some(&written) = user_exact.get(&core_lower).or_else(|| {
            dev_pack.then(|| (!is_excluded(excluded, &core_lower)).then(|| idx.exact.get(&core_lower)).flatten()).flatten()
        }) {
            out.push_str(pre); out.push_str(written); out.push_str(suf); cur += tok.len(); continue;
        }
        let (word_soundex, word_chars) = (soundex_code(&core_lower), core_lower.chars().collect::<Vec<_>>());
        let (mut best, mut best_score) = (None, f32::MAX);
        for cand in user_candidates {
            let same_sdx = word_soundex != [0; 4] && word_soundex == cand.soundex;
            score_cand(&core_lower, &word_chars, word_soundex, cand, false, same_sdx, threshold, &mut best_score, &mut best);
        }
        if dev_pack && alpha_count >= 6 {
            if word_soundex != [0; 4] {
                if let Some(bucket) = idx.by_soundex.get(&word_soundex) {
                    for &ci in bucket {
                        let cand = &idx.candidates[ci];
                        if !is_excluded(excluded, &cand.lower) && !user_exact.contains_key(&cand.lower) {
                            score_cand(&core_lower, &word_chars, word_soundex, cand, true, true, threshold, &mut best_score, &mut best);
                        }
                    }
                }
            }
            if let Some(bucket) = word_chars.first().and_then(|fc| idx.by_first_char.get(fc)) {
                for &ci in bucket {
                    let cand = &idx.candidates[ci];
                    if (word_soundex != [0; 4] && cand.soundex == word_soundex) || is_excluded(excluded, &cand.lower) || user_exact.contains_key(&cand.lower) { continue; }
                    score_cand(&core_lower, &word_chars, word_soundex, cand, true, false, threshold, &mut best_score, &mut best);
                }
            }
        }
        if let Some(rep) = best { out.push_str(pre); out.push_str(rep); out.push_str(suf); } else { out.push_str(&text[cur..cur + tok.len()]); }
        cur += tok.len();
    }
    out
}

fn osa_distance(a_lower: &str, a_chars: &[char], b_lower: &str) -> usize {
    if a_lower.is_ascii() && b_lower.is_ascii() { return fast_damerau_levenshtein(a_lower, b_lower) as usize; }
    let b_chars: Vec<char> = b_lower.chars().collect();
    let (m, n) = (a_chars.len(), b_chars.len());
    if m == 0 { return n; } else if n == 0 { return m; }
    let mut rows = [vec![0usize; n + 1], (0..=n).collect(), vec![0usize; n + 1]];
    let (mut r0, mut r1, mut r2) = (0usize, 1usize, 2usize);
    for i in 1..=m {
        rows[r2][0] = i;
        for j in 1..=n {
            let mut v = (rows[r1][j] + 1).min(rows[r2][j - 1] + 1).min(rows[r1][j - 1] + usize::from(a_chars[i - 1] != b_chars[j - 1]));
            if i > 1 && j > 1 && a_chars[i - 1] == b_chars[j - 2] && a_chars[i - 2] == b_chars[j - 1] { v = v.min(rows[r0][j - 2] + 1); }
            rows[r2][j] = v;
        }
        (r0, r1, r2) = (r1, r2, r0);
    }
    rows[r1][n]
}

fn tokenize_with_ws(text: &str) -> Vec<(&str, &str)> {
    let (mut out, mut pos) = (Vec::new(), 0);
    while pos < text.len() {
        let ws_start = pos;
        pos = text[pos..].find(|c: char| !c.is_whitespace()).map_or(text.len(), |i| pos + i);
        let tok_start = pos;
        pos = text[pos..].find(char::is_whitespace).map_or(text.len(), |i| pos + i);
        if tok_start < pos || ws_start < tok_start { out.push((&text[ws_start..tok_start], &text[tok_start..pos])); }
    }
    out
}

fn extract_punctuation(word: &str) -> (&str, &str) {
    let Some(start) = word.char_indices().find(|(_, c)| c.is_alphanumeric()).map(|(i, _)| i) else { return (word, ""); };
    let end = word.char_indices().rev().find(|(_, c)| c.is_alphanumeric()).map_or(start, |(i, c)| i + c.len_utf8());
    (&word[..start], &word[end..])
}

/// Pure ASCII Soundex encoding returning 4 bytes (all zero if empty/non-ASCII).
pub fn soundex_code(word: &str) -> [u8; 4] {
    let mut letters = word.bytes().filter(|b| b.is_ascii_alphabetic());
    let Some(first) = letters.next() else { return [0; 4] };
    let digit = |b: u8| match b.to_ascii_uppercase() {
        b'B' | b'F' | b'P' | b'V' => b'1', b'C' | b'G' | b'J' | b'K' | b'Q' | b'S' | b'X' | b'Z' => b'2',
        b'D' | b'T' => b'3', b'L' => b'4', b'M' | b'N' => b'5', b'R' => b'6', _ => b'0',
    };
    let (mut out, mut idx, mut prev) = ([b'0'; 4], 1, digit(first));
    out[0] = first.to_ascii_uppercase();
    for b in letters {
        if idx >= 4 { break; }
        let d = digit(b);
        if d != b'0' && d != prev { out[idx] = d; idx += 1; }
        if !matches!(b.to_ascii_uppercase(), b'H' | b'W') { prev = d; }
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn soundex_handles_empty_unicode_and_phonetics() {
        assert_eq!((soundex_code(""), soundex_code("😀")), ([0; 4], [0; 4]));
        assert_eq!(soundex_code("Kubernetes"), soundex_code("Kuberneties"));
        assert_eq!(soundex_code("TypeScript"), soundex_code("Typescrypt"));
    }

    #[test]
    fn phrase_fusion_handles_compound_dev_speech() {
        assert_eq!(apply_vocab("push git hub changes via cube cuddle to post gres", &[], true, 0.25), "push GitHub changes via kubectl to PostgreSQL");
    }

    #[test]
    fn fuzzy_vocab_fixes_misheard_terms_and_transpositions() {
        let entries = vec![DictionaryEntry { spoken: String::new(), written: "Anthropic".into() }];
        assert_eq!(apply_vocab("Using (kuberneties) and anthropik!", &entries, true, 0.25), "Using (Kubernetes) and Anthropic!");
        assert_eq!(apply_vocab("Deploy Kuberentes with Typescirpt and PostrgeSQL", &[], true, 0.25), "Deploy Kubernetes with TypeScript and PostgreSQL");
    }

    #[test]
    fn common_english_words_are_never_corrupted() {
        let prose = "The doctor said the four rustic houses held swift flasks and transformed metal cargo near the helm.";
        assert_eq!(apply_vocab(prose, &[], true, 0.25), prose);
    }

    #[test]
    fn multibyte_emoji_and_cjk_punctuation_never_panic() {
        let entries = vec![DictionaryEntry { spoken: String::new(), written: "Humming".into() }];
        assert_eq!(apply_vocab("「huming」😀", &entries, true, 0.25), "「Humming」😀");
    }

    #[test]
    fn plural_english_and_oauth2_phrases_stay_exact() {
        let line = "Launch the containers using Docker Compose and inspect the health check.";
        assert_eq!(apply_vocab(line, &[], true, 0.25), line);
        assert_eq!(apply_vocab("Authenticate using an OAuth 2 bearer token", &[], true, 0.25), "Authenticate using an OAuth2 bearer token");
    }

    #[test]
    fn shared_dev_vocab_vectors() {
        #[derive(serde::Deserialize)]
        struct VecRow { input: String, expected: String, #[serde(default)] custom: Vec<String> }
        let rows: Vec<VecRow> = serde_json::from_str(include_str!("../testdata/dev_vocab_vectors.json")).unwrap();
        assert!(rows.len() >= 20);
        for row in rows {
            let entries: Vec<DictionaryEntry> = row.custom.into_iter().map(|w| DictionaryEntry { spoken: String::new(), written: w }).collect();
            assert_eq!(apply_vocab(&row.input, &entries, true, 0.25), row.expected, "vocab vector mismatch for {:?}", row.input);
        }
    }
}
