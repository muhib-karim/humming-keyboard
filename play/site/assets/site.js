// Humming website client logic: theme switcher, release feeds, tablists, and deterministic offline sandbox.
// Makes zero third-party network requests (only same-origin updates/latest.json and updates/android.json).
(function () {
  "use strict";

  var THEME_KEY = "humming-theme";
  var REPO = "https://github.com/muhib-karim/humming-keyboard/releases/download/";
  var MIRROR = "https://muhib-karim.github.io/humming-keyboard/updates/";
  var $ = function (sel, root) { return (root || document).querySelector(sel); };
  var $$ = function (sel, root) { return Array.prototype.slice.call((root || document).querySelectorAll(sel)); };

  // 1. Theme manager (Auto / Light / Dark)
  function readTheme() {
    try {
      var val = window.localStorage.getItem(THEME_KEY);
      return val === "light" || val === "dark" ? val : "auto";
    } catch (_e) { return "auto"; }
  }
  function applyTheme(choice) {
    var norm = choice === "light" || choice === "dark" ? choice : "auto";
    var root = document.documentElement;
    var meta = $('meta[name="color-scheme"]');
    if (norm === "auto") delete root.dataset.theme;
    else root.dataset.theme = norm;
    if (meta) meta.setAttribute("content", norm === "auto" ? "light dark" : norm);
    $$("[data-theme-choice]").forEach(function (btn) {
      btn.setAttribute("aria-pressed", String(btn.getAttribute("data-theme-choice") === norm));
    });
  }
  applyTheme(readTheme());
  $$("[data-theme-choice]").forEach(function (btn) {
    btn.addEventListener("click", function () {
      var choice = btn.getAttribute("data-theme-choice");
      try {
        if (choice === "light" || choice === "dark") window.localStorage.setItem(THEME_KEY, choice);
        else window.localStorage.removeItem(THEME_KEY);
      } catch (_e) {}
      applyTheme(choice);
    });
  });
  window.addEventListener("storage", function (ev) {
    if (ev.key === THEME_KEY || ev.key === null) applyTheme(readTheme());
  });

  // 2. Independent release feed hydration (PR #43 contract)
  function json(url) {
    return fetch(url, { cache: "no-store" }).then(function (r) {
      if (!r.ok) throw new Error(url + " " + r.status);
      return r.json();
    });
  }
  function validVersion(v) { return typeof v === "string" && /^\d+\.\d+\.\d+(?:-[A-Za-z0-9.-]+)?$/.test(v); }
  function assetName(url, v) {
    if (typeof url !== "string") return "";
    var direct = REPO + "v" + v + "/";
    return url.indexOf(direct) === 0 ? url.slice(direct.length) : url.indexOf(MIRROR) === 0 ? url.slice(MIRROR.length) : "";
  }
  function setReleaseLink(platform, file, tag, ext) {
    var card = $('.dl[data-platform="' + platform + '"]');
    if (!card || !validVersion(tag) || file !== (platform === "android" ? "Humming-" : "Humming_") + tag + ext) return false;
    var link = $("[data-link]", card), label = $("[data-file]", card);
    var href = REPO + "v" + tag + "/" + encodeURIComponent(file);
    if (link) link.href = href;
    if (platform === "android") $$('[data-primary-android]').forEach(function (cta) { cta.href = href; });
    if (label) label.textContent = file;
    return true;
  }
  function setAltLink(platform, file, tag, ext) {
    var card = $('.dl[data-platform="' + platform + '"]');
    if (!card || !validVersion(tag) || file !== (platform === "android" ? "Humming-" : "Humming_") + tag + ext) return false;
    var link = $("[data-alt-link]", card);
    if (link) link.href = REPO + "v" + tag + "/" + encodeURIComponent(file);
    return true;
  }
  var releaseVersions = { Android: "3.4.3", Desktop: "3.4.3" };
  function showVersion(platform, v) {
    releaseVersions[platform] = v;
    var ver = $("#dl-version");
    if (!ver) return;
    var a = releaseVersions.Android, d = releaseVersions.Desktop;
    ver.textContent = a && a === d ? "Current release: v" + a + "." : [a && "Android: v" + a, d && "Desktop: v" + d].filter(Boolean).join(" · ") + ".";
  }
  if ($(".dl[data-platform]")) {
    json("updates/latest.json").then(function (desk) {
      if (!desk || !validVersion(desk.version) || !desk.platforms) return;
      var v = desk.version, p = desk.platforms;
      var asset = function (k) { return assetName(p[k] && p[k].url, v); };
      var win = setReleaseLink("windows", asset("windows-x86_64-nsis"), v, "_x64-setup.exe");
      setAltLink("windows", asset("windows-x86_64-msi"), v, "_x64_en-US.msi");
      var lin = setReleaseLink("linux", asset("linux-x86_64-appimage"), v, "_amd64.AppImage");
      setAltLink("linux", "Humming_" + v + "_amd64.deb", v, "_amd64.deb");
      var app = asset("darwin-aarch64-app");
      var mac = app.endsWith(".app.tar.gz") && setReleaseLink("macos", app.replace(/\.app\.tar\.gz$/, ".dmg"), v, "_universal.dmg");
      if (app) setAltLink("macos", app, v, "_universal.app.tar.gz");
      setReleaseLink("ios", "Humming_" + v + "_unsigned.ipa", v, "_unsigned.ipa");
      if (win || lin || mac) showVersion("Desktop", v);
    }).catch(function () {});
    json("updates/android.json").then(function (android) {
      if (android && setReleaseLink("android", android.apk, android.versionName, ".apk")) {
        setAltLink("android", "Humming-" + android.versionName + ".aab", android.versionName, ".aab");
        showVersion("Android", android.versionName);
      }
    }).catch(function () {});
  }

  // 3. Accessible keyboard tablist helper
  function initTablist(sel, onSelect) {
    var tablist = $(sel);
    if (!tablist) return;
    var tabs = $$('[role="tab"]', tablist);
    if (!tabs.length) return;
    function activate(tab, moveFocus) {
      tabs.forEach(function (t) {
        var on = t === tab;
        t.setAttribute("aria-selected", String(on));
        t.setAttribute("tabindex", on ? "0" : "-1");
      });
      if (moveFocus) tab.focus({ preventScroll: true });
      if (tablist.scrollWidth > tablist.clientWidth) {
        var left = tab.offsetLeft, right = left + tab.offsetWidth;
        if (left < tablist.scrollLeft) tablist.scrollLeft = Math.max(0, left - 12);
        else if (right > tablist.scrollLeft + tablist.clientWidth) tablist.scrollLeft = right - tablist.clientWidth + 12;
      }
      onSelect(tab);
    }
    tablist.addEventListener("click", function (ev) {
      var tab = ev.target.closest('[role="tab"]');
      if (tab && tablist.contains(tab)) activate(tab, false);
    });
    tablist.addEventListener("keydown", function (ev) {
      var cur = ev.target.closest('[role="tab"]');
      var idx = cur ? tabs.indexOf(cur) : -1;
      var next = ev.key === "ArrowRight" ? (idx + 1) % tabs.length
        : ev.key === "ArrowLeft" ? (idx - 1 + tabs.length) % tabs.length
        : ev.key === "Home" ? 0 : ev.key === "End" ? tabs.length - 1 : -1;
      if (idx !== -1 && next !== -1) { ev.preventDefault(); activate(tabs[next], true); }
    });
  }

  // 4. 10-Mode Pipeline Showcase + Gallery Tabs + Waveform Toggle
  var SAMPLES = {
    clean: ["“Um, let’s ship at 3, no wait, 4pm, comma, and push the branch.”", "Let’s ship at 4pm, and push the branch.", "With Clean mode", "Deterministic Rust / Kotlin / Swift core"],
    "dev-vocab": ["“Run cargo test on cube cuddle with post gres and json rpc via o auth two.”", "Run cargo test on kubectl with PostgreSQL and JSON-RPC via OAuth2.", "With Dev Vocab fusion", "core/src/vocab.rs · -5.47% Fast WER"],
    snippets: ["“Insert my sig and send the release link.”", "Best, Sam\nSend the release link.", "With spoken -> written snippets", "On-device custom replacements + CSV"],
    lists: ["“Sprint tasks, bullet point fix sinc filter, bullet point verify sha two fifty six.”", "Sprint tasks:\n• Fix sinc filter\n• Verify SHA-256", "With spoken List formatting", "Bullet & numbered voice markers"],
    "voice-edit": ["Draft: “Meet Tuesday at 9am.”\nSay: “Change Tuesday to Thursday.”", "Meet Thursday at 9am.", "With offline Voice Edit", "36 shared parity vectors across OSes"],
    command: ["Selection: “sorry for delay will send today”\nHold Ctrl/Cmd+Shift+E: “Make this a polite status update.”", "Thanks for your patience — I will send the updated build today.", "With Command Mode", "Local Ollama / BYOK / offline VoiceEdit"],
    meetings: ["Mic [You] + WASAPI / PipeWire [Remote] → Catch Me Up (last 10m)", "[09:42 · You] Shipped Smart Double-Tap Lock.\n[09:44 · Remote] Ready for v3.3 release.", "Dual-track Botless Meetings", "Zero call bots · meetings.json local"],
    mcp: ["$ humming transcribe call.wav --json\n$ humming mcp  (local-api.json · 127.0.0.1)", "{\"text\":\"Deploy kubectl over gRPC.\",\"rtf\":0.030}\n● 11-tool MCP ready · /v1/streams · protocol 2024-11-05", "CLI, /v1/streams & 11-Tool MCP", "11 tools · stdio + Bearer loopback"],
    whisper: ["Quiet speech at -30 dBFS RMS · Whisper Mode (-54 dB VAD + auto-gain)", "RMS boosted -30.00 → -21.94 dBFS · 0.31% WER with Parakeet 0.6B Best.", "With Whisper Mode + Sinc DSP", "80 Hz HPF · Hann-windowed sinc"],
    bangla: ["Type on QWERTY: “ami bangla likhi, bangladesh 123”", "আমি বাংলা লিখি, বাংলাদেশ ১২৩", "Avro-style Bangla phonetic", "humming-core-fast · 100% Kotlin/Rust parity"]
  };

  var demoPanel = $("#demo-panel"), sampleBefore = $("#sample-before"), sampleAfter = $("#sample-after"), sampleTitle = $("#sample-output-title"), sampleMeta = $("#sample-meta");
  initTablist('#demo [role="tablist"]', function (tab) {
    var d = SAMPLES[tab.getAttribute("data-sample")];
    if (!d || !demoPanel) return;
    demoPanel.setAttribute("aria-labelledby", tab.id);
    sampleBefore.textContent = d[0];
    sampleAfter.textContent = d[1];
    sampleTitle.textContent = d[2];
    if (sampleMeta) sampleMeta.textContent = d[3];
  });

  var waveStrip = $("#waveform-strip"), waveToggle = $("#wave-toggle");
  if (waveStrip && waveToggle) {
    waveToggle.addEventListener("click", function () {
      waveToggle.textContent = waveStrip.classList.toggle("is-paused") ? "Play" : "Pause";
    });
  }

  var galleryKeys = ["all", "android", "desktop", "ios"];
  initTablist('#proof [role="tablist"]', function (tab) {
    var sel = tab.getAttribute("data-gallery");
    galleryKeys.forEach(function (k) {
      var panel = $("#gal-panel-" + k);
      if (!panel) return;
      var active = k === sel;
      panel.hidden = !active;
      if (active) panel.setAttribute("tabindex", "0");
      else panel.removeAttribute("tabindex");
    });
  });

  // 5. Client-side deterministic preview engine (cleanup + Dev Vocab + Avro Bangla)
  var DEV_PHRASES = (
    "visual studio code=VS Code|tailwind c s s=Tailwind CSS|tailwind css=Tailwind CSS|hugging face=Hugging Face|" +
    "web assembly=WebAssembly|sherpa o n n x=sherpa-onnx|sherpa onnx=sherpa-onnx|parakeet t d t=Parakeet TDT|" +
    "whisper c p p=whisper.cpp|cube cuddle=kubectl|kube cuddle=kubectl|kube control=kubectl|type script=TypeScript|" +
    "java script=JavaScript|post gre s q l=PostgreSQL|post gress=PostgreSQL|post gres=PostgreSQL|my s q l=MySQL|" +
    "my sql=MySQL|my sequel=MySQL|s q lite=SQLite|sq lite=SQLite|sequel lite=SQLite|graph q l=GraphQL|" +
    "graph ql=GraphQL|json rpc=JSON-RPC|fast a p i=FastAPI|tensor flow=TensorFlow|pie torch=PyTorch|p y torch=PyTorch|" +
    "open a i=OpenAI|o auth two=OAuth2|o auth 2=OAuth2|oauth 2=OAuth2|chat g p t=ChatGPT|web socket=WebSocket|" +
    "terra form=Terraform|cloud flare=Cloudflare|super base=Supabase|git hub=GitHub|git lab=GitLab|next j s=Next.js|" +
    "node j s=Node.js|c i c d=CI/CD|sha two fifty six=SHA-256|sha 256=SHA-256"
  ).split("|").map(function (p) {
    var kv = p.split("=");
    return [new RegExp("\\b" + kv[0].replace(/[.*+?^${}()|[\]\\]/g, "\\$&") + "\\b", "gi"), kv[1]];
  });

  var DEV_WORDS = {};
  "TypeScript JavaScript WebAssembly Kubernetes kubectl PostgreSQL Postgres SQLite MySQL GraphQL gRPC Protobuf GitHub GitLab PyTorch TensorFlow OpenAI Anthropic OAuth2 Tauri FlorisBoard"
    .split(" ").forEach(function (w) { DEV_WORDS[w.toLowerCase()] = w; });

  var CLEAN_RULES = [
    [/\bnew paragraph\b/gi, "\n\n"], [/\bnew line\b/gi, "\n"], [/\bquestion mark\b/gi, "?"],
    [/\bexclamation (?:mark|point)\b/gi, "!"], [/\b(?:full stop|period)\b/gi, "."],
    [/\bcomma\b/gi, ","], [/\bsemicolon\b/gi, ";"], [/\bcolon\b/gi, ":"],
    [/(^|[.!?]\s+|\n)[^.!?\n]*[.!?]\s+(?:scratch that|never mind|forget that|delete that|strike that)[.!,]?\s*/gi, "$1"],
    [/(\$?\b[\w'’$%:.\-]+),\s+(?:no wait|no,?\s*wait|actually|sorry|or rather|no),\s+([\w'’$%:.\-]+)/gi, "$2"],
    [/\b[\w'’$%:.\-]+,?\s+(?:sorry,?\s*i\s+mean|i\s+mean|scratch\s+that)\s*,?\s+/gi, ""],
    [/(\b\w+\s+[\w'’]*[a-z]),\s*(?:u+m+|u+h+m*|e+r+m+|e+r+|h+m+|m+h*m+|you know|like)\s*,\s*([a-z])/gi, "$1 $2"],
    [/\b(?:u+m+|u+h+m*|e+r+m+|e+r+|h+m+|m+h*m+)\b[,.]?/gi, ""],
    [/(^|[,.!?;:]|\n)\s*you know,/gi, "$1"],
    [/(^[\s,]*|[.!?]\s+)(?:so|okay,?\s*so|ok,?\s*so|like|basically|alright,?\s*so),\s*/gi, "$1"],
    [/\b([A-Za-z]+)\s+\1\b/gi, "$1"]
  ];

  function cleanDictation(raw) {
    var s = String(raw || "").trim();
    if (!s) return "";
    CLEAN_RULES.forEach(function (r) { s = s.replace(r[0], r[1]); });
    DEV_PHRASES.forEach(function (r) { s = s.replace(r[0], r[1]); });
    s = s.replace(/\b[A-Za-z][A-Za-z0-9]*\b/g, function (w) {
      var low = w.toLowerCase();
      return Object.prototype.hasOwnProperty.call(DEV_WORDS, low) ? DEV_WORDS[low] : w;
    });
    if (/\bbullet points?\b/i.test(s)) {
      var parts = s.split(/[,.;]?\s*\bbullet points?\b[:,]?\s*/i).map(function (p) { return p.replace(/^[,.\s]+|[,.\s]+$/g, ""); }).filter(Boolean);
      if (parts.length > 1) {
        return parts[0].charAt(0).toUpperCase() + parts[0].slice(1) + ":\n" + parts.slice(1).map(function (it) {
          return "• " + it.charAt(0).toUpperCase() + it.slice(1);
        }).join("\n");
      }
    }
    s = s.replace(/\n[ \t]*[,.;:!?]+/g, "\n").replace(/[ \t]*\n[ \t]*/g, "\n").replace(/,+\n/g, "\n")
      .replace(/[,.;:!?](?:[ \t]*[,.;:!?])+/g, function (run) {
        if (run === "...") return "...";
        var compact = run.replace(/\s+/g, "");
        return compact.charAt(compact.length - 1) || "";
      })
      .replace(/(^|\n)[ \t]*[,.;:]+[ \t]*/g, "$1").replace(/[ \t]+([,.;:!?])/g, "$1")
      .replace(/([,;:!?])([A-Za-z0-9])/g, "$1 $2").replace(/\.([A-Za-z])/g, ". $1")
      .replace(/[ \t]{2,}/g, " ").trim().replace(/\bi\b/g, "I");
    for (var pass = 0; pass < 2; pass++) {
      s = s.replace(/(^|[^.][.!?][ \t]+|\n[ \t]*)([a-z])/g, function (_, p, ch) { return p + ch.toUpperCase(); });
    }
    return s && !/[.!?\n…]$/.test(s) ? s + "." : s;
  }

  var BANGLA_HASANTA = "\u09CD", BANGLA_CONSONANTS = {}, BANGLA_VOWELS = {}, CAPITALS = "OIUTDNRS", VOWEL_CHARS = "aeiouAEIOU";
  "kkh=ক্ষ kh=খ k=ক q=ক x=ক্স gg=জ্ঞ gh=ঘ g=গ Ng=ঙ NG=ঞ chh=ছ ch=চ c=চ jh=ঝ j=জ Th=ঠ T=ট Dh=ঢ D=ড N=ণ th=থ t=ত dh=ধ d=দ n=ন ph=ফ f=ফ p=প bh=ভ v=ভ b=ব m=ম z=য r=র l=ল Rh=ঢ় R=ড় Sh=ষ sh=শ S=শ s=স h=হ"
    .split(" ").forEach(function (kv) { var p = kv.split("="); BANGLA_CONSONANTS[p[0]] = p[1]; });
  "rri=ঋ,ৃ OI=ঐ,ৈ OU=ঔ,ৌ oo=উ,ু ee=ঈ,ী a=আ,া i=ই,ি I=ঈ,ী u=উ,ু U=ঊ,ূ e=এ,ে O=ও,ো o=অ,"
    .split(" ").forEach(function (kv) { var p = kv.split("="); BANGLA_VOWELS[p[0]] = p[1].split(","); });

  function transliterateBangla(latin) {
    if (!latin) return "";
    var s = "", raw = String(latin);
    for (var k = 0; k < raw.length; k++) {
      var ch = raw.charAt(k), isUp = ch >= "A" && ch <= "Z";
      s += !isUp || CAPITALS.indexOf(ch) !== -1 || (ch === "G" && k > 0 && raw.charAt(k - 1) === "N") ? ch : ch.toLowerCase();
    }
    var out = "", afterCons = false, joinable = false, wordStart = true, i = 0;
    while (i < s.length) {
      var c = s.charAt(i);
      if (c >= "0" && c <= "9") { out += String.fromCharCode(0x09e6 + c.charCodeAt(0) - 48); afterCons = joinable = false; wordStart = true; i++; continue; }
      if (!((c >= "a" && c <= "z") || (c >= "A" && c <= "Z"))) { out += c; afterCons = joinable = false; wordStart = true; i++; continue; }
      if (wordStart && i + 1 < s.length && c === "o" && (s.charAt(i + 1) === "i" || s.charAt(i + 1) === "u")) {
        out += s.charAt(i + 1) === "i" ? "ঐ" : "ঔ"; afterCons = joinable = wordStart = false; i += 2; continue;
      }
      if (s.slice(i, i + 2) === "ng") {
        var nx = s.charAt(i + 2);
        if (nx && VOWEL_CHARS.indexOf(nx) !== -1) { if (joinable) out += BANGLA_HASANTA; out += "ঙ"; afterCons = joinable = true; }
        else { out += "ং"; afterCons = joinable = false; }
        wordStart = false; i += 2; continue;
      }
      if (c === "y" || c === "w") {
        if (joinable) { out += BANGLA_HASANTA + (c === "y" ? "য" : "ব"); afterCons = true; }
        else if (c === "y") { out += "য়"; afterCons = true; }
        else if (s.charAt(i + 1) && VOWEL_CHARS.indexOf(s.charAt(i + 1)) !== -1) { out += "ওয়"; afterCons = true; }
        else { out += "ও"; afterCons = false; }
        joinable = wordStart = false; i++; continue;
      }
      var matched = false;
      for (var len = Math.min(3, s.length - i); len >= 1; len--) {
        var key = s.slice(i, i + len);
        if (Object.prototype.hasOwnProperty.call(BANGLA_VOWELS, key)) {
          out += BANGLA_VOWELS[key][afterCons ? 1 : 0]; afterCons = joinable = wordStart = false; matched = true; i += len; break;
        }
        if (Object.prototype.hasOwnProperty.call(BANGLA_CONSONANTS, key)) {
          if (joinable) out += BANGLA_HASANTA;
          out += BANGLA_CONSONANTS[key]; afterCons = joinable = matched = true; wordStart = false; i += len; break;
        }
      }
      if (!matched) { out += c; afterCons = joinable = wordStart = false; i++; }
    }
    return out;
  }

  var liveInput = $("#live-input"), liveOutput = $("#live-output"), liveOutputLabel = $("#live-output-label"), liveInputLabel = $("#live-input-label");
  var liveModeButtons = $$("[data-live-mode]"), activeLiveMode = "cleanup";
  function renderLivePreview() {
    if (!liveInput || !liveOutput) return;
    var text = liveInput.value, bangla = activeLiveMode === "bangla";
    liveOutput.textContent = text ? (bangla ? transliterateBangla(text) : cleanDictation(text)) : (bangla ? "Type romanized Bangla above (e.g. ami bangla likhi)." : "Type noisy speech text above to preview cleanup.");
    if (liveOutputLabel) liveOutputLabel.textContent = bangla ? "Local Avro Bangla phonetic output" : "Local Clean + Dev Vocab output";
    if (liveInputLabel) liveInputLabel.textContent = bangla ? "Type romanized Bangla to transliterate locally (T/D/N/R/Sh/Ng capitals supported):" : "Type or pick a noisy transcript to run deterministic cleanup locally:";
  }
  function setLiveMode(mode) {
    activeLiveMode = mode === "bangla" ? "bangla" : "cleanup";
    liveModeButtons.forEach(function (b) { b.setAttribute("aria-pressed", String(b.getAttribute("data-live-mode") === activeLiveMode)); });
    renderLivePreview();
  }
  if (liveInput && liveOutput) {
    liveInput.addEventListener("input", renderLivePreview);
    liveModeButtons.forEach(function (btn) {
      btn.addEventListener("click", function () {
        var mode = btn.getAttribute("data-live-mode");
        if (mode === "bangla" && liveInput.value.indexOf("Um, ") === 0) liveInput.value = "ami bangla likhi, kemon acho 123?";
        else if (mode === "cleanup" && liveInput.value === "ami bangla likhi, kemon acho 123?") liveInput.value = "Um, deploy cube cuddle and post gres on git hub at 3, no wait, 4pm.";
        setLiveMode(mode);
      });
    });
    $$("[data-preset]").forEach(function (btn) {
      btn.addEventListener("click", function () {
        liveInput.value = btn.getAttribute("data-preset") || "";
        setLiveMode(btn.getAttribute("data-preset-mode") || "cleanup");
      });
    });
    renderLivePreview();
  }
})();
