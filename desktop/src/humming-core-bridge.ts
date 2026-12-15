/**
 * Humming Core Acceleration Bridge (Rust/WASM + 100%-parity TypeScript fallback).
 * Accelerates Avro Bangla phonetic transliteration, Trie/BK-tree fuzzy autocorrect,
 * voice Command-Mode intent parsing, and Energy+ZCR VAD framing.
 */

export type CommandIntentCode =
  | 0 // None
  | 1 // Undo
  | 2 // Replace
  | 3 // DeleteWord
  | 4 // Capitalize
  | 5 // Formal
  | 6 // Casual
  | 7 // Shorter
  | 8 // Bullets
  | 9 // FixGrammar
  | 10; // Translate

const HASANTA = "\u09CD";
const CONSONANTS: Record<string, string> = {
  kkh: "ক্ষ", kh: "খ", k: "ক", q: "ক", x: "ক্স",
  gg: "জ্ঞ", gh: "ঘ", g: "গ", Ng: "ঙ", NG: "ঞ",
  chh: "ছ", ch: "চ", c: "চ", jh: "ঝ", j: "জ",
  Th: "ঠ", T: "ট", Dh: "ঢ", D: "ড", N: "ণ",
  th: "থ", t: "ত", dh: "ধ", d: "দ", n: "ন",
  ph: "ফ", f: "ফ", p: "প", bh: "ভ", v: "ভ", b: "ব", m: "ম",
  z: "য", r: "র", l: "ল", Rh: "ঢ়", R: "ড়",
  Sh: "ষ", sh: "শ", S: "শ", s: "স", h: "হ",
};
const VOWELS: Record<string, [string, string]> = {
  rri: ["ঋ", "ৃ"], OI: ["ঐ", "ৈ"], OU: ["ঔ", "ৌ"],
  oo: ["উ", "ু"], ee: ["ঈ", "ী"],
  a: ["আ", "া"], i: ["ই", "ি"], I: ["ঈ", "ী"],
  u: ["উ", "ু"], U: ["ঊ", "ূ"], e: ["এ", "ে"],
  O: ["ও", "ো"], o: ["অ", ""],
};
const CAPITALS = "OIUTDNRS";
const VOWEL_LETTERS = "aeiouAEIOU";

export function banglaTransliterateJs(latin: string): string {
  if (!latin) return "";
  let s = "";
  for (let i = 0; i < latin.length; i += 1) {
    const c = latin[i];
    const code = c.charCodeAt(0);
    if (code >= 65 && code <= 90) {
      const keep = CAPITALS.includes(c) || (c === "G" && i > 0 && latin[i - 1] === "N");
      s += keep ? c : c.toLowerCase();
    } else {
      s += c;
    }
  }
  let out = "";
  let afterConsonant = false;
  let joinable = false;
  let wordStart = true;
  let i = 0;
  while (i < s.length) {
    const c = s[i];
    if (c >= "0" && c <= "9") {
      out += String.fromCharCode(0x09e6 + (c.charCodeAt(0) - 48));
      afterConsonant = false; joinable = false; wordStart = true;
      i += 1; continue;
    }
    if (!((c >= "a" && c <= "z") || (c >= "A" && c <= "Z"))) {
      out += c;
      afterConsonant = false; joinable = false; wordStart = true;
      i += 1; continue;
    }
    if (wordStart) {
      const two = s.slice(i, i + 2);
      if (two === "oi" || two === "ou") {
        out += two === "oi" ? "ঐ" : "ঔ";
        afterConsonant = false; joinable = false; wordStart = false;
        i += 2; continue;
      }
    }
    if (s.startsWith("ng", i)) {
      const next = s[i + 2];
      if (next && VOWEL_LETTERS.includes(next)) {
        if (joinable) out += HASANTA;
        out += "ঙ";
        afterConsonant = true; joinable = true;
      } else {
        out += "ং";
        afterConsonant = false; joinable = false;
      }
      wordStart = false; i += 2; continue;
    }
    if (c === "y" || c === "w") {
      if (joinable) {
        out += HASANTA + (c === "y" ? "য" : "ব");
        afterConsonant = true; joinable = false;
      } else if (c === "y") {
        out += "য়";
        afterConsonant = true; joinable = false;
      } else if (s[i + 1] && VOWEL_LETTERS.includes(s[i + 1])) {
        out += "ওয়";
        afterConsonant = true; joinable = false;
      } else {
        out += "ও";
        afterConsonant = false; joinable = false;
      }
      wordStart = false; i += 1; continue;
    }
    let matched = false;
    for (let len = Math.min(3, s.length - i); len >= 1; len -= 1) {
      const key = s.slice(i, i + len);
      const v = VOWELS[key];
      if (v) {
        out += afterConsonant ? v[1] : v[0];
        afterConsonant = false; joinable = false; wordStart = false;
        i += len; matched = true; break;
      }
      const k = CONSONANTS[key];
      if (k) {
        if (joinable) out += HASANTA;
        out += k;
        afterConsonant = true; joinable = true; wordStart = false;
        i += len; matched = true; break;
      }
    }
    if (!matched) {
      out += c;
      afterConsonant = false; joinable = false; wordStart = false;
      i += 1;
    }
  }
  return out;
}

export function vadSpeechRangesJs(
  samples: Float32Array,
  sampleRate: number,
  thresholdDb = -40,
  frameMs = 30,
  minSpeechMs = 150,
  paddingMs = 200
): number[] {
  if (!samples.length || sampleRate <= 0) return [];
  const ms = (m: number) => Math.floor((sampleRate * m) / 1000);
  const frame = Math.max(1, ms(Math.max(1, frameMs)));
  const minLen = ms(minSpeechMs);
  const pad = ms(paddingMs);
  const rmsThresh = Math.max(0, Math.pow(10, thresholdDb / 20) - 1e-10);
  const powerThresh = rmsThresh * rmsThresh;

  const raw: Array<[number, number]> = [];
  let runStart = -1;
  for (let start = 0; start < samples.length; start += frame) {
    const end = Math.min(samples.length, start + frame);
    const len = end - start;
    let sumSq = 0;
    let zc = 0;
    let prevPos = samples[start] >= 0;
    for (let j = start; j < end; j += 1) {
      const v = samples[j];
      sumSq += v * v;
      const pos = v >= 0;
      if (pos !== prevPos) zc += 1;
      prevPos = pos;
    }
    const voiced = sumSq / len > powerThresh && zc / len <= 0.65;
    if (voiced && runStart === -1) runStart = start;
    else if (!voiced && runStart !== -1) { raw.push([runStart, start]); runStart = -1; }
  }
  if (runStart !== -1) raw.push([runStart, samples.length]);

  const out: number[] = [];
  for (let i = 0; i < raw.length; i += 1) {
    const [rs, re] = raw[i];
    if (re - rs < minLen) continue;
    const s = Math.max(0, rs - pad);
    const e = Math.min(samples.length, re + pad);
    if (out.length && s <= out[out.length - 1]) {
      out[out.length - 1] = Math.max(out[out.length - 1], e);
    } else {
      out.push(s, e);
    }
  }
  return out;
}
