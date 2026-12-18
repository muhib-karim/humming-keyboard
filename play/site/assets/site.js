// Humming website client logic: theme switcher, independent release feeds,
// accessible keyboard tablists, and deterministic offline pipeline sandbox.
// Makes zero third-party network requests (only same-origin updates/latest.json and updates/android.json).
(function () {
  "use strict";

  var THEME_KEY = "humming-theme";
  var REPO = "https://github.com/muhib-karim/humming-keyboard/releases/download/";
  var MIRROR = "https://muhib-karim.github.io/humming-keyboard/updates/";

  // 1. Theme manager (Auto / Light / Dark), synced via <meta name="color-scheme"> and data-theme.
  function readStoredTheme() {
    try {
      var val = window.localStorage.getItem(THEME_KEY);
      return val === "light" || val === "dark" ? val : "auto";
    } catch (_err) {
      return "auto";
    }
  }

  function writeStoredTheme(choice) {
    try {
      if (choice === "light" || choice === "dark") {
        window.localStorage.setItem(THEME_KEY, choice);
      } else {
        window.localStorage.removeItem(THEME_KEY);
      }
    } catch (_err) {
      // Ignore storage quota or private-mode access errors.
    }
  }

  function applyTheme(choice) {
    var normalized = choice === "light" || choice === "dark" ? choice : "auto";
    var root = document.documentElement;
    var meta = document.querySelector('meta[name="color-scheme"]');
    if (normalized === "auto") {
      delete root.dataset.theme;
      if (meta) meta.setAttribute("content", "light dark");
    } else {
      root.dataset.theme = normalized;
      if (meta) meta.setAttribute("content", normalized);
    }
    var buttons = document.querySelectorAll("[data-theme-choice]");
    for (var i = 0; i < buttons.length; i++) {
      var active = buttons[i].getAttribute("data-theme-choice") === normalized;
      buttons[i].setAttribute("aria-pressed", String(active));
    }
  }

  applyTheme(readStoredTheme());

  var themeButtons = document.querySelectorAll("[data-theme-choice]");
  for (var t = 0; t < themeButtons.length; t++) {
    themeButtons[t].addEventListener("click", function (ev) {
      var choice = ev.currentTarget.getAttribute("data-theme-choice");
      writeStoredTheme(choice);
      applyTheme(choice);
    });
  }

  window.addEventListener("storage", function (ev) {
    if (ev.key === THEME_KEY || ev.key === null) {
      applyTheme(readStoredTheme());
    }
  });

  // 2. Independent release feed hydration (PR #43 contract).
  // A missing or malformed feed must never overwrite another platform's static GitHub Releases link.
  function json(url) {
    return fetch(url, { cache: "no-store" }).then(function (r) {
      if (!r.ok) throw new Error(url + " " + r.status);
      return r.json();
    });
  }

  function validVersion(value) {
    return typeof value === "string" && /^\d+\.\d+\.\d+(?:-[A-Za-z0-9.-]+)?$/.test(value);
  }

  function assetName(url, version) {
    if (typeof url !== "string") return "";
    var direct = REPO + "v" + version + "/";
    if (url.indexOf(direct) === 0) return url.slice(direct.length);
    if (url.indexOf(MIRROR) === 0) return url.slice(MIRROR.length);
    return "";
  }

  function setReleaseLink(platform, file, tag, extension) {
    var card = document.querySelector('.dl[data-platform="' + platform + '"]');
    var expected = (platform === "android" ? "Humming-" : "Humming_") + tag + extension;
    if (!card || !validVersion(tag) || file !== expected) return false;
    var link = card.querySelector("[data-link]");
    var label = card.querySelector("[data-file]");
    if (link) link.href = REPO + "v" + tag + "/" + encodeURIComponent(file);
    if (label) label.textContent = file;
    return true;
  }

  var releaseVersions = {};
  function showVersion(platform, version) {
    releaseVersions[platform] = version;
    var ver = document.getElementById("dl-version");
    if (!ver) return;
    var android = releaseVersions.Android;
    var desktop = releaseVersions.Desktop;
    ver.textContent = android && android === desktop
      ? "Current release: v" + android + "."
      : [android && "Android: v" + android, desktop && "Desktop: v" + desktop].filter(Boolean).join(" · ") + ".";
  }

  if (document.querySelector(".dl[data-platform]")) {
    json("updates/latest.json").then(function (desk) {
      if (!desk || !validVersion(desk.version) || !desk.platforms) return;
      var v = desk.version;
      var p = desk.platforms;
      var namedAsset = function (key) { return assetName(p[key] && p[key].url, v); };
      var windows = setReleaseLink("windows", namedAsset("windows-x86_64-nsis"), v, "_x64-setup.exe");
      var linux = setReleaseLink("linux", namedAsset("linux-x86_64-appimage"), v, "_amd64.AppImage");
      var app = namedAsset("darwin-aarch64-app");
      var mac = app.endsWith(".app.tar.gz")
        && setReleaseLink("macos", app.replace(/\.app\.tar\.gz$/, ".dmg"), v, "_universal.dmg");
      if (windows || linux || mac) showVersion("Desktop", v);
    }).catch(function () { /* keep static desktop links */ });

    json("updates/android.json").then(function (android) {
      if (android && setReleaseLink("android", android.apk, android.versionName, ".apk")) {
        showVersion("Android", android.versionName);
      }
    }).catch(function () { /* keep static Android link */ });
  }

  // 3. Accessible keyboard tablist helper (selection follows focus, horizontal scrollLeft adjust only).
  function revealTabInScroller(tablist, tab) {
    if (!tablist || !tab || tablist.scrollWidth <= tablist.clientWidth) return;
    var left = tab.offsetLeft;
    var right = left + tab.offsetWidth;
    if (left < tablist.scrollLeft) {
      tablist.scrollLeft = Math.max(0, left - 12);
    } else if (right > tablist.scrollLeft + tablist.clientWidth) {
      tablist.scrollLeft = right - tablist.clientWidth + 12;
    }
  }

  function initTablist(tablistSelector, onSelect) {
    var tablist = document.querySelector(tablistSelector);
    if (!tablist) return;
    var tabs = Array.prototype.slice.call(tablist.querySelectorAll('[role="tab"]'));
    if (!tabs.length) return;

    function activate(tab, moveFocus) {
      for (var i = 0; i < tabs.length; i++) {
        var selected = tabs[i] === tab;
        tabs[i].setAttribute("aria-selected", String(selected));
        tabs[i].setAttribute("tabindex", selected ? "0" : "-1");
      }
      if (moveFocus) tab.focus({ preventScroll: true });
      revealTabInScroller(tablist, tab);
      onSelect(tab);
    }

    tablist.addEventListener("click", function (ev) {
      var tab = ev.target.closest('[role="tab"]');
      if (tab && tablist.contains(tab)) {
        activate(tab, false);
      }
    });

    tablist.addEventListener("keydown", function (ev) {
      var current = ev.target.closest('[role="tab"]');
      if (!current) return;
      var idx = tabs.indexOf(current);
      if (idx === -1) return;
      var nextIdx = -1;
      if (ev.key === "ArrowRight") nextIdx = (idx + 1) % tabs.length;
      else if (ev.key === "ArrowLeft") nextIdx = (idx - 1 + tabs.length) % tabs.length;
      else if (ev.key === "Home") nextIdx = 0;
      else if (ev.key === "End") nextIdx = tabs.length - 1;
      if (nextIdx !== -1) {
        ev.preventDefault();
        activate(tabs[nextIdx], true);
      }
    });
  }

  // 4. 10-Mode Pipeline Showcase + Interface Gallery tabs.
  var SAMPLES = {
    clean: {
      before: "“Um, let’s ship at 3, no wait, 4pm, comma, and push the branch.”",
      after: "Let’s ship at 4pm, and push the branch.",
      title: "With Clean mode",
      meta: "Deterministic Rust / Kotlin / Swift core"
    },
    "dev-vocab": {
      before: "“Run cargo test on cube cuddle with post gres and json rpc via o auth two.”",
      after: "Run cargo test on kubectl with PostgreSQL and JSON-RPC via OAuth2.",
      title: "With Dev Vocab fusion",
      meta: "core/src/vocab.rs · -1.49% Fast WER"
    },
    snippets: {
      before: "“Insert my sig and send the release link.”",
      after: "Best, Sam\nSend the release link.",
      title: "With spoken -> written snippets",
      meta: "On-device custom replacements + CSV"
    },
    lists: {
      before: "“Sprint tasks, bullet point fix sinc filter, bullet point verify sha two fifty six.”",
      after: "Sprint tasks:\n• Fix sinc filter\n• Verify SHA-256",
      title: "With spoken List formatting",
      meta: "Bullet & numbered voice markers"
    },
    "voice-edit": {
      before: "Draft: “Meet Tuesday at 9am.”\nSay: “Change Tuesday to Thursday.”",
      after: "Meet Thursday at 9am.",
      title: "With offline Voice Edit",
      meta: "36 shared parity vectors across OSes"
    },
    command: {
      before: "Selection: “sorry for delay will send today”\nHold Ctrl/Cmd+Shift+E: “Make this a polite status update.”",
      after: "Thanks for your patience — I will send the updated build today.",
      title: "With Command Mode",
      meta: "Local Ollama / BYOK / offline VoiceEdit"
    },
    meetings: {
      before: "Mic [You] + WASAPI / PipeWire [Remote] → Catch Me Up (last 10m)",
      after: "[09:42 · You] Shipped 80 Hz HPF.\n[09:44 · Remote] Ready for v3.0 QA.",
      title: "Dual-track Botless Meetings",
      meta: "Zero call bots · meetings.json local"
    },
    mcp: {
      before: "POST /mcp · 127.0.0.1 · Bearer token · JSON-RPC 2.0 (2024-11-05)",
      after: "humming_search_meetings({ query: \"release\" }) → [09:44 · Remote] Ready for v3.0 QA.",
      title: "Loopback MCP & HTTP API",
      meta: "8 tools on 127.0.0.1 · Claude & Cursor"
    },
    whisper: {
      before: "Quiet speech at -30 dBFS RMS · Whisper Mode (-54 dB VAD + auto-gain)",
      after: "RMS boosted -30.00 → -21.94 dBFS · 0.31% WER with Parakeet 0.6B Best.",
      title: "With Whisper Mode + Sinc DSP",
      meta: "80 Hz HPF · Hann-windowed sinc"
    },
    bangla: {
      before: "Type on QWERTY: “ami bangla likhi, bangladesh 123”",
      after: "আমি বাংলা লিখি, বাংলাদেশ ১২৩",
      title: "Avro-style Bangla phonetic",
      meta: "humming-core-fast · 100% Kotlin/Rust parity"
    }
  };

  var demoPanel = document.getElementById("demo-panel");
  var sampleBefore = document.getElementById("sample-before");
  var sampleAfter = document.getElementById("sample-after");
  var sampleTitle = document.getElementById("sample-output-title");
  var sampleMeta = document.getElementById("sample-meta");

  initTablist('#demo [role="tablist"]', function (tab) {
    var key = tab.getAttribute("data-sample");
    var data = SAMPLES[key];
    if (!data || !demoPanel) return;
    demoPanel.setAttribute("aria-labelledby", tab.id);
    sampleBefore.textContent = data.before;
    sampleAfter.textContent = data.after;
    sampleTitle.textContent = data.title;
    if (sampleMeta) sampleMeta.textContent = data.meta;
  });

  var galleryPanels = {
    all: document.getElementById("gal-panel-all"),
    android: document.getElementById("gal-panel-android"),
    desktop: document.getElementById("gal-panel-desktop"),
    ios: document.getElementById("gal-panel-ios")
  };

  var waveStrip = document.getElementById("waveform-strip");
  var waveToggle = document.getElementById("wave-toggle");
  if (waveStrip && waveToggle) {
    waveToggle.addEventListener("click", function () {
      var paused = waveStrip.classList.toggle("is-paused");
      waveToggle.textContent = paused ? "Play" : "Pause";
    });
  }

  initTablist('#proof [role="tablist"]', function (tab) {
    var selectedKey = tab.getAttribute("data-gallery");
    var keys = Object.keys(galleryPanels);
    for (var i = 0; i < keys.length; i++) {
      var k = keys[i];
      var panel = galleryPanels[k];
      if (!panel) continue;
      var active = k === selectedKey;
      panel.hidden = !active;
      if (active) panel.setAttribute("tabindex", "0");
      else panel.removeAttribute("tabindex");
    }
  });

  // 5. Client-side deterministic preview engine (cleanup + Dev Vocab + Avro Bangla).
  var DEV_PHRASES = [
    ["visual studio code", "VS Code"],
    ["tailwind c s s", "Tailwind CSS"],
    ["tailwind css", "Tailwind CSS"],
    ["hugging face", "Hugging Face"],
    ["web assembly", "WebAssembly"],
    ["sherpa o n n x", "sherpa-onnx"],
    ["sherpa onnx", "sherpa-onnx"],
    ["parakeet t d t", "Parakeet TDT"],
    ["whisper c p p", "whisper.cpp"],
    ["cube cuddle", "kubectl"],
    ["kube cuddle", "kubectl"],
    ["kube control", "kubectl"],
    ["type script", "TypeScript"],
    ["java script", "JavaScript"],
    ["post gre s q l", "PostgreSQL"],
    ["post gress", "PostgreSQL"],
    ["post gres", "PostgreSQL"],
    ["my s q l", "MySQL"],
    ["my sql", "MySQL"],
    ["my sequel", "MySQL"],
    ["s q lite", "SQLite"],
    ["sq lite", "SQLite"],
    ["sequel lite", "SQLite"],
    ["graph q l", "GraphQL"],
    ["graph ql", "GraphQL"],
    ["json rpc", "JSON-RPC"],
    ["fast a p i", "FastAPI"],
    ["tensor flow", "TensorFlow"],
    ["pie torch", "PyTorch"],
    ["p y torch", "PyTorch"],
    ["open a i", "OpenAI"],
    ["o auth two", "OAuth2"],
    ["o auth 2", "OAuth2"],
    ["oauth 2", "OAuth2"],
    ["chat g p t", "ChatGPT"],
    ["web socket", "WebSocket"],
    ["terra form", "Terraform"],
    ["cloud flare", "Cloudflare"],
    ["super base", "Supabase"],
    ["git hub", "GitHub"],
    ["git lab", "GitLab"],
    ["next j s", "Next.js"],
    ["node j s", "Node.js"],
    ["c i c d", "CI/CD"],
    ["sha two fifty six", "SHA-256"],
    ["sha 256", "SHA-256"]
  ];

  var DEV_WORDS = {
    typescript: "TypeScript",
    javascript: "JavaScript",
    webassembly: "WebAssembly",
    kubernetes: "Kubernetes",
    kubectl: "kubectl",
    postgresql: "PostgreSQL",
    postgres: "Postgres",
    sqlite: "SQLite",
    mysql: "MySQL",
    graphql: "GraphQL",
    grpc: "gRPC",
    protobuf: "Protobuf",
    github: "GitHub",
    gitlab: "GitLab",
    pytorch: "PyTorch",
    tensorflow: "TensorFlow",
    openai: "OpenAI",
    anthropic: "Anthropic",
    oauth2: "OAuth2",
    tauri: "Tauri",
    florisboard: "FlorisBoard"
  };

  function escapeRegExp(str) {
    return str.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
  }

  function cleanDictation(raw) {
    var s = String(raw || "").trim();
    if (!s) return "";

    // Spoken punctuation commands
    s = s
      .replace(/\bnew paragraph\b/gi, "\n\n")
      .replace(/\bnew line\b/gi, "\n")
      .replace(/\bquestion mark\b/gi, "?")
      .replace(/\bexclamation (?:mark|point)\b/gi, "!")
      .replace(/\b(?:full stop|period)\b/gi, ".")
      .replace(/\bcomma\b/gi, ",")
      .replace(/\bsemicolon\b/gi, ";")
      .replace(/\bcolon\b/gi, ":");

    // Sentence-level retractions and numeric/entity restarts
    s = s.replace(/(^|[.!?]\s+|\n)[^.!?\n]*[.!?]\s+(?:scratch that|never mind|forget that|delete that|strike that)[.!,]?\s*/gi, "$1");
    s = s.replace(/(\$?\b[\w'’$%:.\-]+),\s+(?:no wait|no,?\s*wait|actually|sorry|or rather|no),\s+([\w'’$%:.\-]+)/gi, "$2");
    s = s.replace(/\b[\w'’$%:.\-]+,?\s+(?:sorry,?\s*i\s+mean|i\s+mean|scratch\s+that)\s*,?\s+/gi, "");

    // Fillers and discourse openers
    s = s.replace(/(\b\w+\s+[\w'’]*[a-z]),\s*(?:u+m+|u+h+m*|e+r+m+|e+r+|h+m+|m+h*m+|you know|like)\s*,\s*([a-z])/gi, "$1 $2");
    s = s.replace(/\b(?:u+m+|u+h+m*|e+r+m+|e+r+|h+m+|m+h*m+)\b[,.]?/gi, "");
    s = s.replace(/(^|[,.!?;:]|\n)\s*you know,/gi, "$1");
    s = s.replace(/(^[\s,]*|[.!?]\s+)(?:so|okay,?\s*so|ok,?\s*so|like|basically|alright,?\s*so),\s*/gi, "$1");

    // Collapse duplicate adjacent words ("I I think" -> "I think")
    s = s.replace(/\b([A-Za-z]+)\s+\1\b/gi, "$1");

    // Dev Vocab compound fusion + canonical casing
    for (var i = 0; i < DEV_PHRASES.length; i++) {
      var rule = DEV_PHRASES[i];
      var re = new RegExp("\\b" + escapeRegExp(rule[0]) + "\\b", "gi");
      s = s.replace(re, rule[1]);
    }
    s = s.replace(/\b[A-Za-z][A-Za-z0-9]*\b/g, function (word) {
      var lower = word.toLowerCase();
      return Object.prototype.hasOwnProperty.call(DEV_WORDS, lower) ? DEV_WORDS[lower] : word;
    });

    // Spoken bullet points ("Groceries, bullet point oat milk, bullet point coffee beans.")
    if (/\bbullet points?\b/i.test(s)) {
      var parts = s.split(/[,.;]?\s*\bbullet points?\b[:,]?\s*/i).map(function (p) {
        return p.replace(/^[,.\s]+|[,.\s]+$/g, "");
      }).filter(Boolean);
      if (parts.length > 1) {
        var head = parts[0];
        var bullets = [];
        for (var b = 1; b < parts.length; b++) {
          var item = parts[b];
          bullets.push("• " + item.charAt(0).toUpperCase() + item.slice(1));
        }
        return head.charAt(0).toUpperCase() + head.slice(1) + ":\n" + bullets.join("\n");
      }
    }

    // Spacing, punctuation collapse, and capitalization
    s = s
      .replace(/\n[ \t]*[,.;:!?]+/g, "\n")
      .replace(/[ \t]*\n[ \t]*/g, "\n")
      .replace(/,+\n/g, "\n")
      .replace(/[,.;:!?](?:[ \t]*[,.;:!?])+/g, function (run) {
        if (run === "...") return "...";
        var compact = run.replace(/\s+/g, "");
        return compact.charAt(compact.length - 1) || "";
      })
      .replace(/(^|\n)[ \t]*[,.;:]+[ \t]*/g, "$1")
      .replace(/[ \t]+([,.;:!?])/g, "$1")
      .replace(/([,;:!?])([A-Za-z0-9])/g, "$1 $2")
      .replace(/\.([A-Za-z])/g, ". $1")
      .replace(/[ \t]{2,}/g, " ")
      .trim();

    s = s.replace(/\bi\b/g, "I");
    for (var pass = 0; pass < 2; pass++) {
      s = s.replace(/(^|[^.][.!?][ \t]+|\n[ \t]*)([a-z])/g, function (_, prefix, ch) {
        return prefix + ch.toUpperCase();
      });
    }
    if (s && !/[.!?\n…]$/.test(s)) {
      s += ".";
    }
    return s;
  }

  // Exact Avro-style Bangla phonetic transliteration matching BanglaPhonetic.kt / rust/humming-core/src/bangla.rs.
  var BANGLA_HASANTA = "\u09CD";
  var BANGLA_CONSONANTS = {
    kkh: "ক্ষ", kh: "খ", k: "ক", q: "ক",
    x: "ক্স",
    gg: "জ্ঞ", gh: "ঘ", g: "গ",
    Ng: "ঙ", NG: "ঞ",
    chh: "ছ", ch: "চ", c: "চ",
    jh: "ঝ", j: "জ",
    Th: "ঠ", T: "ট", Dh: "ঢ", D: "ড",
    N: "ণ",
    th: "থ", t: "ত", dh: "ধ", d: "দ",
    n: "ন",
    ph: "ফ", f: "ফ", p: "প",
    bh: "ভ", v: "ভ", b: "ব", m: "ম",
    z: "য", r: "র", l: "ল",
    Rh: "ঢ়", R: "ড়",
    Sh: "ষ", sh: "শ", S: "শ", s: "স",
    h: "হ"
  };
  var BANGLA_VOWELS = {
    rri: ["ঋ", "ৃ"],
    OI: ["ঐ", "ৈ"],
    OU: ["ঔ", "ৌ"],
    oo: ["উ", "ু"],
    ee: ["ঈ", "ী"],
    a: ["আ", "া"],
    i: ["ই", "ি"],
    I: ["ঈ", "ী"],
    u: ["উ", "ু"],
    U: ["ঊ", "ূ"],
    e: ["এ", "ে"],
    O: ["ও", "ো"],
    o: ["অ", ""]
  };
  var BANGLA_CAPITALS = "OIUTDNRS";
  var BANGLA_VOWEL_LETTERS = "aeiouAEIOU";

  function normalizeBanglaInput(input) {
    var out = "";
    for (var i = 0; i < input.length; i++) {
      var ch = input.charAt(i);
      var isUpper = ch >= "A" && ch <= "Z";
      var isNg = ch === "G" && i > 0 && input.charAt(i - 1) === "N";
      if (!isUpper || BANGLA_CAPITALS.indexOf(ch) !== -1 || isNg) {
        out += ch;
      } else {
        out += ch.toLowerCase();
      }
    }
    return out;
  }

  function transliterateBangla(latin) {
    if (!latin) return "";
    var s = normalizeBanglaInput(String(latin));
    var out = "";
    var afterConsonant = false;
    var joinable = false;
    var wordStart = true;
    var i = 0;

    while (i < s.length) {
      var c = s.charAt(i);
      if (c >= "0" && c <= "9") {
        out += String.fromCharCode(0x09e6 + (c.charCodeAt(0) - 48));
        afterConsonant = false;
        joinable = false;
        wordStart = true;
        i++;
        continue;
      }
      if (!((c >= "a" && c <= "z") || (c >= "A" && c <= "Z"))) {
        out += c;
        afterConsonant = false;
        joinable = false;
        wordStart = true;
        i++;
        continue;
      }
      if (wordStart && i + 1 < s.length && c === "o") {
        var nextOiOu = s.charAt(i + 1);
        if (nextOiOu === "i" || nextOiOu === "u") {
          out += nextOiOu === "i" ? "ঐ" : "ঔ";
          afterConsonant = false;
          joinable = false;
          wordStart = false;
          i += 2;
          continue;
        }
      }
      if (s.slice(i, i + 2) === "ng") {
        var nextNg = s.charAt(i + 2);
        if (nextNg && BANGLA_VOWEL_LETTERS.indexOf(nextNg) !== -1) {
          if (joinable) out += BANGLA_HASANTA;
          out += "ঙ";
          afterConsonant = true;
          joinable = true;
        } else {
          out += "ং";
          afterConsonant = false;
          joinable = false;
        }
        wordStart = false;
        i += 2;
        continue;
      }
      if (c === "y" || c === "w") {
        if (joinable) {
          out += BANGLA_HASANTA + (c === "y" ? "য" : "ব");
          afterConsonant = true;
          joinable = false;
        } else if (c === "y") {
          out += "য়";
          afterConsonant = true;
          joinable = false;
        } else if (s.charAt(i + 1) && BANGLA_VOWEL_LETTERS.indexOf(s.charAt(i + 1)) !== -1) {
          out += "ওয়";
          afterConsonant = true;
          joinable = false;
        } else {
          out += "ও";
          afterConsonant = false;
          joinable = false;
        }
        wordStart = false;
        i++;
        continue;
      }

      var matched = false;
      var maxLen = Math.min(3, s.length - i);
      for (var len = maxLen; len >= 1; len--) {
        var key = s.slice(i, i + len);
        if (Object.prototype.hasOwnProperty.call(BANGLA_VOWELS, key)) {
          var v = BANGLA_VOWELS[key];
          out += afterConsonant ? v[1] : v[0];
          afterConsonant = false;
          joinable = false;
          matched = true;
          wordStart = false;
          i += len;
          break;
        }
        if (Object.prototype.hasOwnProperty.call(BANGLA_CONSONANTS, key)) {
          if (joinable) out += BANGLA_HASANTA;
          out += BANGLA_CONSONANTS[key];
          afterConsonant = true;
          joinable = true;
          matched = true;
          wordStart = false;
          i += len;
          break;
        }
      }
      if (!matched) {
        out += c;
        afterConsonant = false;
        joinable = false;
        wordStart = false;
        i++;
      }
    }
    return out;
  }

  var liveInput = document.getElementById("live-input");
  var liveOutput = document.getElementById("live-output");
  var liveOutputLabel = document.getElementById("live-output-label");
  var liveInputLabel = document.getElementById("live-input-label");
  var liveModeButtons = document.querySelectorAll("[data-live-mode]");
  var presetButtons = document.querySelectorAll("[data-preset]");
  var activeLiveMode = "cleanup";

  function renderLivePreview() {
    if (!liveInput || !liveOutput) return;
    var text = liveInput.value;
    if (activeLiveMode === "bangla") {
      liveOutput.textContent = text ? transliterateBangla(text) : "Type romanized Bangla above (e.g. ami bangla likhi).";
      if (liveOutputLabel) liveOutputLabel.textContent = "Local Avro Bangla phonetic output";
      if (liveInputLabel) liveInputLabel.textContent = "Type romanized Bangla to transliterate locally (T/D/N/R/Sh/Ng capitals supported):";
    } else {
      liveOutput.textContent = text ? cleanDictation(text) : "Type noisy speech text above to preview cleanup.";
      if (liveOutputLabel) liveOutputLabel.textContent = "Local Clean + Dev Vocab output";
      if (liveInputLabel) liveInputLabel.textContent = "Type or pick a noisy transcript to run deterministic cleanup locally:";
    }
  }

  function setLiveMode(mode) {
    activeLiveMode = mode === "bangla" ? "bangla" : "cleanup";
    for (var i = 0; i < liveModeButtons.length; i++) {
      var isSelected = liveModeButtons[i].getAttribute("data-live-mode") === activeLiveMode;
      liveModeButtons[i].setAttribute("aria-pressed", String(isSelected));
    }
    renderLivePreview();
  }

  if (liveInput && liveOutput) {
    liveInput.addEventListener("input", renderLivePreview);
    for (var m = 0; m < liveModeButtons.length; m++) {
      liveModeButtons[m].addEventListener("click", function (ev) {
        var mode = ev.currentTarget.getAttribute("data-live-mode");
        if (mode === "bangla" && liveInput.value.indexOf("Um, ") === 0) {
          liveInput.value = "ami bangla likhi, kemon acho 123?";
        } else if (mode === "cleanup" && liveInput.value === "ami bangla likhi, kemon acho 123?") {
          liveInput.value = "Um, deploy cube cuddle and post gres on git hub at 3, no wait, 4pm.";
        }
        setLiveMode(mode);
      });
    }
    for (var pIdx = 0; pIdx < presetButtons.length; pIdx++) {
      presetButtons[pIdx].addEventListener("click", function (ev) {
        var btn = ev.currentTarget;
        liveInput.value = btn.getAttribute("data-preset") || "";
        setLiveMode(btn.getAttribute("data-preset-mode") || "cleanup");
      });
    }
    renderLivePreview();
  }
})();
