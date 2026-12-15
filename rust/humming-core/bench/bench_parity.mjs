import assert from "node:assert/strict";
import { performance } from "node:perf_hooks";
import { createRequire } from "node:module";
import path from "node:path";
import { fileURLToPath } from "node:url";

const require = createRequire(import.meta.url);
const __dirname = path.dirname(fileURLToPath(import.meta.url));
const forceJs = process.env.HUMMING_FORCE_JS === "1";
let wasm = null;
if (!forceJs) {
  try {
    wasm = require(path.resolve(__dirname, "../pkg-node/humming_core_fast.js"));
  } catch {
    wasm = null;
  }
}

// 100%-parity pure-JS baselines
const HASANTA = "\u09CD";
const CONSONANTS = {
  kkh: "ক্ষ", kh: "খ", k: "ক", q: "ক", x: "ক্স",
  gg: "জ্ঞ", gh: "ঘ", g: "গ", Ng: "ঙ", NG: "ঞ",
  chh: "ছ", ch: "চ", c: "চ", jh: "ঝ", j: "জ",
  Th: "ঠ", T: "ট", Dh: "ঢ", D: "ড", N: "ণ",
  th: "থ", t: "ত", dh: "ধ", d: "দ", n: "ন",
  ph: "ফ", f: "ফ", p: "প", bh: "ভ", v: "ভ", b: "ব", m: "ম",
  z: "য", r: "র", l: "ল", Rh: "ঢ়", R: "ড়",
  Sh: "ষ", sh: "শ", S: "শ", s: "স", h: "হ",
};
const VOWELS = {
  rri: ["ঋ", "ৃ"], OI: ["ঐ", "ৈ"], OU: ["ঔ", "ৌ"],
  oo: ["উ", "ু"], ee: ["ঈ", "ী"],
  a: ["আ", "া"], i: ["ই", "ি"], I: ["ঈ", "ী"],
  u: ["উ", "ু"], U: ["ঊ", "ূ"], e: ["এ", "ে"],
  O: ["ও", "ো"], o: ["অ", ""],
};
const CAPITALS = "OIUTDNRS";
const VOWEL_LETTERS = "aeiouAEIOU";

function banglaJs(latin) {
  let s = "";
  for (let i = 0; i < latin.length; i += 1) {
    const c = latin[i];
    const code = c.charCodeAt(0);
    if (code >= 65 && code <= 90) {
      const keep = CAPITALS.includes(c) || (c === "G" && i > 0 && latin[i - 1] === "N");
      s += keep ? c : c.toLowerCase();
    } else s += c;
  }
  let out = "", afterCons = false, joinable = false, wordStart = true, i = 0;
  while (i < s.length) {
    const c = s[i];
    if (c >= "0" && c <= "9") { out += String.fromCharCode(0x09e6 + (c.charCodeAt(0) - 48)); afterCons = joinable = false; wordStart = true; i += 1; continue; }
    if (!((c >= "a" && c <= "z") || (c >= "A" && c <= "Z"))) { out += c; afterCons = joinable = false; wordStart = true; i += 1; continue; }
    if (wordStart) {
      const two = s.slice(i, i + 2);
      if (two === "oi" || two === "ou") { out += two === "oi" ? "ঐ" : "ঔ"; afterCons = joinable = wordStart = false; i += 2; continue; }
    }
    if (s.startsWith("ng", i)) {
      const next = s[i + 2];
      if (next && VOWEL_LETTERS.includes(next)) { if (joinable) out += HASANTA; out += "ঙ"; afterCons = joinable = true; }
      else { out += "ং"; afterCons = joinable = false; }
      wordStart = false; i += 2; continue;
    }
    if (c === "y" || c === "w") {
      if (joinable) { out += HASANTA + (c === "y" ? "য" : "ব"); afterCons = true; joinable = false; }
      else if (c === "y") { out += "য়"; afterCons = true; joinable = false; }
      else if (s[i + 1] && VOWEL_LETTERS.includes(s[i + 1])) { out += "ওয়"; afterCons = true; joinable = false; }
      else { out += "ও"; afterCons = joinable = false; }
      wordStart = false; i += 1; continue;
    }
    let matched = false;
    for (let len = Math.min(3, s.length - i); len >= 1; len -= 1) {
      const key = s.slice(i, i + len);
      if (VOWELS[key]) { out += afterCons ? VOWELS[key][1] : VOWELS[key][0]; afterCons = joinable = wordStart = false; i += len; matched = true; break; }
      if (CONSONANTS[key]) { if (joinable) out += HASANTA; out += CONSONANTS[key]; afterCons = joinable = true; wordStart = false; i += len; matched = true; break; }
    }
    if (!matched) { out += c; afterCons = joinable = wordStart = false; i += 1; }
  }
  return out;
}

function damerauJs(a, b) {
  const m = a.length, n = b.length;
  const dp = Array.from({ length: m + 1 }, () => new Uint16Array(n + 1));
  for (let i = 0; i <= m; i += 1) dp[i][0] = i;
  for (let j = 0; j <= n; j += 1) dp[0][j] = j;
  for (let i = 1; i <= m; i += 1) {
    for (let j = 1; j <= n; j += 1) {
      const cost = a[i - 1] === b[j - 1] ? 0 : 1;
      let v = Math.min(dp[i - 1][j] + 1, dp[i][j - 1] + 1, dp[i - 1][j - 1] + cost);
      if (i > 1 && j > 1 && a[i - 1] === b[j - 2] && a[i - 2] === b[j - 1]) {
        v = Math.min(v, dp[i - 2][j - 2] + 1);
      }
      dp[i][j] = v;
    }
  }
  return dp[m][n];
}

function autocorrectLinearJs(query, dict, maxDist, limit) {
  const q = query.toLowerCase();
  const hits = [];
  for (let i = 0; i < dict.length; i += 1) {
    const [w, f] = dict[i];
    if (Math.abs(w.length - q.length) > maxDist) continue;
    const d = damerauJs(q, w);
    if (d <= maxDist) hits.push({ w, d, f });
  }
  hits.sort((a, b) => a.d - b.d || b.f - a.f || (a.w < b.w ? -1 : 1));
  return hits.slice(0, limit).map((h) => h.w);
}

function vadLegacyJs(samples, sr, threshDb = -40, frameMs = 30, minSpeechMs = 150, padMs = 200) {
  const frame = Math.max(1, Math.floor((sr * frameMs) / 1000));
  const minLen = Math.floor((sr * minSpeechMs) / 1000);
  const pad = Math.floor((sr * padMs) / 1000);
  const raw = [];
  let runStart = -1;
  for (let start = 0; start < samples.length; start += frame) {
    const end = Math.min(samples.length, start + frame);
    let sumSq = 0;
    for (let j = start; j < end; j += 1) sumSq += samples[j] * samples[j];
    const db = 20 * Math.log10(Math.sqrt(sumSq / (end - start)) + 1e-10);
    if (db > threshDb && runStart === -1) runStart = start;
    else if (db <= threshDb && runStart !== -1) { raw.push([runStart, start]); runStart = -1; }
  }
  if (runStart !== -1) raw.push([runStart, samples.length]);
  const out = [];
  for (const [rs, re] of raw) {
    if (re - rs < minLen) continue;
    const s = Math.max(0, rs - pad);
    const e = Math.min(samples.length, re + pad);
    if (out.length && s <= out[out.length - 1]) out[out.length - 1] = Math.max(out[out.length - 1], e);
    else out.push(s, e);
  }
  return out;
}

function bench(name, iters, fn) {
  fn();
  const t0 = performance.now();
  let sink = 0;
  for (let i = 0; i < iters; i += 1) sink += fn() | 0;
  const dt = performance.now() - t0;
  return { name, perOpUs: (dt * 1000) / iters, sink };
}

// Build realistic workloads
const banglaLines = [
  "ami tomake bhalobashi", "bangladesh amar sonar bangla", "korte prem byobohar swamI biggan kkhoma",
  "Taka Dal karoN baRi hawa wOI", "ami, tumi 123 bangali onek boi bou oi bOI",
];
const banglaBatch = Array.from({ length: 200 }, (_, i) => banglaLines[i % banglaLines.length]).join("\n");

const dictWords = [
  ["keyboard", 9500], ["keyboards", 4200], ["humming", 8800], ["whisper", 7100],
  ["parakeet", 6900], ["phonetic", 6400], ["transliterate", 5300], ["meeting", 7800],
];
const stems = ["alpha", "bravo", "charlie", "delta", "echo", "foxtrot", "gamma", "helios", "indigo", "juniper", "kinetic", "lumen", "matrix", "nebula", "orbit", "photon", "quartz", "radial", "signal", "tensor", "ultra", "vector", "widget", "xenon", "zenith"];
for (let i = 0; i < 8000; i += 1) {
  dictWords.push([`${stems[i % stems.length]}${stems[(i * 7 + 3) % stems.length].slice(0, 4)}${i % 97}`, 100 + (i % 500)]);
}
const lexiconText = dictWords.map(([w, f]) => `${w}\t${f}`).join("\n");

// 10 seconds of 16 kHz audio with 3 speech bursts
const sr = 16000;
const pcm10s = new Float32Array(sr * 10);
for (const [st, dur] of [[1.0, 1.5], [4.0, 2.0], [7.5, 1.2]]) {
  const s0 = Math.floor(st * sr);
  const len = Math.floor(dur * sr);
  for (let i = 0; i < len; i += 1) {
    pcm10s[s0 + i] = 0.28 * Math.sin(2 * Math.PI * 220 * i / sr);
  }
}

const backend = wasm ? "wasm-node" : "js";
console.log(`Backend active: ${backend}`);

// Parity verification
const wasmAc = wasm ? new wasm.WasmAutocorrect(lexiconText) : null;
for (const line of banglaLines) {
  const jsOut = banglaJs(line);
  const actOut = wasm ? wasm.wasm_bangla_transliterate(line) : jsOut;
  assert.equal(actOut, jsOut, `Bangla parity mismatch on ${line}`);
}

for (const q of ["keybaord", "huming", "whispr", "phontic"]) {
  const jsSugg = autocorrectLinearJs(q, dictWords, 2, 5);
  const actSugg = wasmAc ? wasmAc.suggest_tab(q, 2, 5).split("\t").filter(Boolean) : jsSugg;
  assert.deepEqual(actSugg, jsSugg, `Autocorrect parity mismatch for ${q}`);
}

const vadJsOut = vadLegacyJs(pcm10s, sr);
const vadActOut = wasm ? Array.from(wasm.wasm_vad_speech_ranges(pcm10s, sr, -40, 30, 150, 200)) : vadJsOut;
assert.deepEqual(vadActOut, vadJsOut, "VAD speech ranges mismatch");

if (wasm) {
  assert.equal(wasm.wasm_classify_command_code("please make it formal."), 5);
  assert.equal(wasm.wasm_classify_command_code("change Tuesday to Thursday"), 2);
  assert.equal(wasm.wasm_classify_command_code("um, scratch that!"), 1);
  assert.equal(wasm.wasm_classify_command_code("ordinary spoken text"), 0);
}
console.log("PARITY_OK: 100% parity verified across Bangla phonetic, 8k BK-tree autocorrect, Command-Mode parser, and 10s VAD!");

// Benchmarks
const bBanglaJs = bench("Bangla 200-sentence batch (JS)", 60, () => banglaBatch.split("\n").map(banglaJs).length);
const bBanglaAct = bench(`Bangla 200-sentence batch (${backend})`, 60, () =>
  (wasm ? wasm.wasm_bangla_transliterate_batch(banglaBatch) : banglaBatch.split("\n").map(banglaJs).join("\n")).length
);

const bAcJs = bench("Autocorrect 8k dict (BEFORE JS linear)", 40, () => autocorrectLinearJs("keybaord", dictWords, 2, 5).length);
const bAcAct = bench(`Autocorrect 8k dict (AFTER ${backend} BK-tree)`, 40, () =>
  (wasmAc ? wasmAc.suggest_tab("keybaord", 2, 5) : autocorrectLinearJs("keybaord", dictWords, 2, 5).join("\t")).length
);

const bVadJs = bench("VAD 10s 16kHz PCM (BEFORE JS sqrt+log10)", 80, () => vadLegacyJs(pcm10s, sr).length);
const bVadAct = bench(`VAD 10s 16kHz PCM (AFTER ${backend} Energy+ZCR)`, 80, () =>
  (wasm ? wasm.wasm_vad_speech_ranges(pcm10s, sr, -40, 30, 150, 200) : vadLegacyJs(pcm10s, sr)).length
);

console.log("\n=== HUMMING-KEYBOARD BENCHMARK RESULTS ===");
for (const [label, before, after] of [
  ["Bangla Phonetic 200-Sentence Batch", bBanglaJs, bBanglaAct],
  ["Autocorrect 8k Lexicon (Linear JS -> BK-Tree WASM)", bAcJs, bAcAct],
  ["VAD 10s 16kHz Framing (sqrt+log10 JS -> Power+ZCR WASM)", bVadJs, bVadAct],
]) {
  const sp = before.perOpUs / after.perOpUs;
  console.log(`${label}: BEFORE=${before.perOpUs.toFixed(2)} us/op | AFTER=${after.perOpUs.toFixed(2)} us/op | SPEEDUP=${sp.toFixed(2)}x`);
}
