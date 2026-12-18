/**
 * Humming Core Acceleration Bridge (Rust/WASM + 100%-parity TypeScript fallback).
 * Accelerates Avro Bangla phonetic transliteration, Trie/BK-tree fuzzy autocorrect,
 * voice Command-Mode intent parsing, and Energy+ZCR VAD framing.
 */
export type CommandIntentCode = 0 | 1 | 2 | 3 | 4 | 5 | 6 | 7 | 8 | 9 | 10;

const HASANTA = "\u09CD";
const CAPITALS = "OIUTDNRS";
const VOWELS_RE = /[aeiouAEIOU]/;
const CONSONANTS: Record<string, string> = Object.fromEntries(
  "kkh=ক্ষ kh=খ k=ক q=ক x=ক্স gg=জ্ঞ gh=ঘ g=গ Ng=ঙ NG=ঞ chh=ছ ch=চ c=চ jh=ঝ j=জ Th=ঠ T=ট Dh=ঢ D=ড N=ণ th=থ t=ত dh=ধ d=দ n=ন ph=ফ f=ফ p=প bh=ভ v=ভ b=ব m=ম z=য r=র l=ল Rh=ঢ় R=ড় Sh=ষ sh=শ S=শ s=স h=হ"
    .split(" ").map((kv) => kv.split("=")),
);
const VOWELS: Record<string, [string, string]> = Object.fromEntries(
  "rri=ঋ,ৃ OI=ঐ,ৈ OU=ঔ,ৌ oo=উ,ু ee=ঈ,ী a=আ,া i=ই,ি I=ঈ,ী u=উ,ু U=ঊ,ূ e=এ,ে O=ও,ো o=অ,"
    .split(" ").map((kv) => { const [k, v] = kv.split("="); return [k, v.split(",") as [string, string]]; }),
);

export function banglaTransliterateJs(latin: string): string {
  if (!latin) return "";
  let s = "";
  for (let i = 0; i < latin.length; i += 1) {
    const c = latin[i], code = c.charCodeAt(0);
    s += code >= 65 && code <= 90 && !CAPITALS.includes(c) && !(c === "G" && i > 0 && latin[i - 1] === "N") ? c.toLowerCase() : c;
  }
  let out = "", afterCons = false, joinable = false, wordStart = true, i = 0;
  while (i < s.length) {
    const c = s[i];
    if (c >= "0" && c <= "9") { out += String.fromCharCode(0x09e6 + c.charCodeAt(0) - 48); afterCons = joinable = false; wordStart = true; i += 1; continue; }
    if (!((c >= "a" && c <= "z") || (c >= "A" && c <= "Z"))) { out += c; afterCons = joinable = false; wordStart = true; i += 1; continue; }
    if (wordStart && (s.slice(i, i + 2) === "oi" || s.slice(i, i + 2) === "ou")) {
      out += s[i + 1] === "i" ? "ঐ" : "ঔ"; afterCons = joinable = wordStart = false; i += 2; continue;
    }
    if (s.startsWith("ng", i)) {
      if (VOWELS_RE.test(s[i + 2] || "")) { if (joinable) out += HASANTA; out += "ঙ"; afterCons = joinable = true; }
      else { out += "ং"; afterCons = joinable = false; }
      wordStart = false; i += 2; continue;
    }
    if (c === "y" || c === "w") {
      if (joinable) { out += HASANTA + (c === "y" ? "য" : "ব"); afterCons = true; }
      else if (c === "y") { out += "য়"; afterCons = true; }
      else if (VOWELS_RE.test(s[i + 1] || "")) { out += "ওয়"; afterCons = true; }
      else { out += "ও"; afterCons = false; }
      joinable = wordStart = false; i += 1; continue;
    }
    let matched = false;
    for (let len = Math.min(3, s.length - i); len >= 1; len -= 1) {
      const key = s.slice(i, i + len);
      if (VOWELS[key]) { out += VOWELS[key][afterCons ? 1 : 0]; afterCons = joinable = wordStart = false; i += len; matched = true; break; }
      if (CONSONANTS[key]) { if (joinable) out += HASANTA; out += CONSONANTS[key]; afterCons = joinable = matched = true; wordStart = false; i += len; break; }
    }
    if (!matched) { out += c; afterCons = joinable = wordStart = false; i += 1; }
  }
  return out;
}

export function vadSpeechRangesJs(samples: Float32Array, sampleRate: number, thresholdDb = -40, frameMs = 30, minSpeechMs = 150, paddingMs = 200): number[] {
  if (!samples.length || sampleRate <= 0) return [];
  const ms = (m: number) => Math.floor((sampleRate * m) / 1000);
  const frame = Math.max(1, ms(Math.max(1, frameMs))), minLen = ms(minSpeechMs), pad = ms(paddingMs);
  const rmsThresh = Math.max(0, Math.pow(10, thresholdDb / 20) - 1e-10), powerThresh = rmsThresh * rmsThresh;
  const raw: Array<[number, number]> = [];
  let runStart = -1;
  for (let start = 0; start < samples.length; start += frame) {
    const end = Math.min(samples.length, start + frame), len = end - start;
    let sumSq = 0, zc = 0, prevPos = samples[start] >= 0;
    for (let j = start; j < end; j += 1) {
      const v = samples[j], pos = v >= 0;
      sumSq += v * v;
      if (pos !== prevPos) zc += 1;
      prevPos = pos;
    }
    const voiced = sumSq / len > powerThresh && zc / len <= 0.65;
    if (voiced && runStart === -1) runStart = start;
    else if (!voiced && runStart !== -1) { raw.push([runStart, start]); runStart = -1; }
  }
  if (runStart !== -1) raw.push([runStart, samples.length]);
  const out: number[] = [];
  for (const [rs, re] of raw) {
    if (re - rs < minLen) continue;
    const s = Math.max(0, rs - pad), e = Math.min(samples.length, re + pad);
    if (out.length && s <= out[out.length - 1]) out[out.length - 1] = Math.max(out[out.length - 1], e);
    else out.push(s, e);
  }
  return out;
}
