// Humming website client logic: same-origin release feed hydration + accessible tab switchers.
// Makes zero third-party network requests (only same-origin updates/latest.json and updates/android.json).
(function () {
  "use strict";
  var REPO = "https://github.com/muhib-karim/humming-keyboard/releases/download/";
  var MIRROR = "https://muhib-karim.github.io/humming-keyboard/updates/";

  function json(url) {
    return fetch(url, { cache: "no-store" }).then(function (r) {
      if (!r.ok) throw new Error(url + " " + r.status);
      return r.json();
    });
  }

  // The two feeds are mirrored independently. A missing or malformed feed must
  // never overwrite the static GitHub Releases link for another platform.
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

  json("updates/latest.json").then(function (desk) {
    if (!desk || !validVersion(desk.version) || !desk.platforms) return;
    var v = desk.version, p = desk.platforms;
    var namedAsset = function (key) { return assetName(p[key] && p[key].url, v); };
    var windows = setReleaseLink("windows", namedAsset("windows-x86_64-nsis"), v, "_x64-setup.exe");
    var linux = setReleaseLink("linux", namedAsset("linux-x86_64-appimage"), v, "_amd64.AppImage");
    var app = namedAsset("darwin-aarch64-app");
    var mac = app.endsWith(".app.tar.gz")
      && setReleaseLink("macos", app.replace(/\.app\.tar\.gz$/, ".dmg"), v, "_universal.dmg");
    if (windows || linux || mac) showVersion("Desktop", v);
  }).catch(function () { /* keep the static desktop links */ });

  json("updates/android.json").then(function (android) {
    if (android && setReleaseLink("android", android.apk, android.versionName, ".apk")) {
      showVersion("Android", android.versionName);
    }
  }).catch(function () { /* keep the static Android link */ });

  function setupArrowKeyNav(tabButtons, activate) {
    tabButtons.forEach(function (btn, idx) {
      btn.addEventListener("keydown", function (ev) {
        var nextIdx = -1;
        if (ev.key === "ArrowRight") nextIdx = (idx + 1) % tabButtons.length;
        else if (ev.key === "ArrowLeft") nextIdx = (idx - 1 + tabButtons.length) % tabButtons.length;
        else if (ev.key === "Home") nextIdx = 0;
        else if (ev.key === "End") nextIdx = tabButtons.length - 1;
        if (nextIdx >= 0) {
          ev.preventDefault();
          tabButtons[nextIdx].focus();
          activate(tabButtons[nextIdx]);
        }
      });
    });
  }

  var DEMOS = {
    clean: {
      inLabel: "Raw speech (spoken aloud)",
      inText: "\"um so let's meet at 3, no wait, 4pm and uh bring the printed slides\"",
      outLabel: "Typed into your app",
      badge: "100% offline · Clean mode",
      outText: "Let's meet at 4pm and bring the printed slides.",
      meta: "Clean mode can remove fillers, apply a spoken correction, and add punctuation on device."
    },
    vocab: {
      inLabel: "Raw speech + compound dev dictation",
      inText: "\"push git hub changes via cube cuddle for anthropik on post gres\"",
      outLabel: "Normalized developer vocabulary",
      badge: "Dev Pack + Fuzzy Soundex",
      outText: "Push GitHub changes via kubectl for Anthropic on PostgreSQL.",
      meta: "Combines multi-word spoken phrase fusion with Soundex + bounded Levenshtein dictionary matching and stop-word safety guards."
    },
    lists: {
      inLabel: "Raw speech (spoken list)",
      inText: "\"groceries bullet point eggs bullet point oat milk bullet point sourdough\"",
      outLabel: "Formatted Markdown list",
      badge: "100% offline · Smart lists",
      outText: "Groceries:\n- Eggs\n- Oat milk\n- Sourdough",
      meta: "Say “bullet point” to make a list, or use a sequence like “first, second, third” in supported modes."
    },
    edit: {
      inLabel: "Existing text + voice command",
      inText: "In field: \"See you Tuesday at noon\"\nYou say: \"change Tuesday to Thursday\"",
      outLabel: "Edited in place",
      badge: "Offline · Edit by voice",
      outText: "See you Thursday at noon",
      meta: "Speak the edit as its own phrase when you want to change text you have already entered."
    },
    command: {
      inLabel: "Selected text + Ctrl/Cmd+Shift+E",
      inText: "Selected: \"hey can we move the call to next week maybe?\"\nYou say: \"make it polite for email\"",
      outLabel: "Rewritten right over selection",
      badge: "Local Ollama or BYOK · Command Mode",
      outText: "Could we reschedule our call to next week? Please let me know what times work best for you.",
      meta: "Desktop Command Mode can use local Ollama. If you choose a remote provider, selected text is sent to that provider, not your audio."
    },
    meetings: {
      inLabel: "Dual-track mic + system audio + notes",
      inText: "Notes: \"- confirm WASAPI loopback\"\n[00:14 · You]: \"Does WASAPI capture remote speakers without a bot?\"\n[00:26 · Remote]: \"Yes, send the release notes by Friday.\"",
      outLabel: "Synthesized Markdown + speaker citations",
      badge: "Dual-track example · No call bot",
      outText: "## Action Items\n- [00:26 · Remote] Send the release notes by Friday.\n- [00:14 · You] Confirm WASAPI loopback capture & tag release.",
      meta: "On desktop, capture your mic and supported system-audio sources separately. macOS requires a loopback device for system audio."
    },
    mcp: {
      inLabel: "Claude Desktop / Cursor -> POST /mcp",
      inText: "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/call\",\"params\":{\"name\":\"humming_search_meetings\",\"arguments\":{\"query\":\"WASAPI Friday\"}}}",
      outLabel: "Loopback MCP JSON-RPC 2.0 response",
      badge: "127.0.0.1 Bearer Auth · Built-in MCP",
      outText: "[00:26 · Remote] Yes, send the release notes by Friday.",
      meta: "Zero cloud relay: exposes 5 local MCP tools plus /v1/transcribe, /v1/cleanup, /v1/meetings, and /v1/history on 127.0.0.1."
    },
    whisper: {
      inLabel: "Soft voice (-50 dB quiet room)",
      inText: "[80 Hz HPF -> Whisper Mode +4.5x auto-gain + -54 dB VAD + rolling live overlay draft]",
      outLabel: "Crisp punctuation without shouting",
      badge: "Offline · Desktop Whisper Mode",
      outText: "Push the release branch after lunch and close the open issues.",
      meta: "80 Hz high-pass filtering and anti-aliased sinc resampling keep quiet articulation clear."
    },
    bangla: {
      inLabel: "QWERTY phonetic typing (Android)",
      inText: "ami bangla likhi",
      outLabel: "Bangla script (Latin 1 tap away)",
      badge: "100% offline · Avro conventions",
      outText: "আমি বাংলা লিখি",
      meta: "Pure Kotlin Avro-style phonetic engine built into the Android keyboard with retroflex capitals and vowel conjuncts."
    }
  };

  var productTabs = Array.from(document.querySelectorAll("[data-product]"));
  if (productTabs.length) {
    function showProduct(button) {
      productTabs.forEach(function (tab) {
        var selected = tab === button;
        var panel = document.getElementById(tab.getAttribute("aria-controls"));
        tab.setAttribute("aria-selected", String(selected));
        tab.tabIndex = selected ? 0 : -1;
        panel.hidden = !selected;
        panel.tabIndex = selected ? 0 : -1;
      });
    }
    productTabs.forEach(function (tab) {
      tab.addEventListener("click", function () { showProduct(tab); });
    });
    setupArrowKeyNav(productTabs, showProduct);
    showProduct(productTabs[window.matchMedia("(min-width: 851px)").matches ? 1 : 0]);
    document.querySelector(".product-tabs").hidden = false;
  }

  var sampleButtons = Array.from(document.querySelectorAll("[data-sample]"));
  if (sampleButtons.length) {
    // Static examples: these controls never request microphone access or send data.
    var samples = {
      clean: ["“Um, let’s meet at 3, no wait, 4pm.”", "Let’s meet at 4pm."],
      list: ["“Groceries, bullet point eggs, bullet point oat milk.”", "Groceries:\n• Eggs\n• Oat milk"],
      edit: ["In the draft: “See you Tuesday.”\nSay: “Change Tuesday to Thursday.”", "See you Thursday."]
    };
    var beforeSample = document.getElementById("sample-before");
    var afterSample = document.getElementById("sample-after");
    sampleButtons.forEach(function (button) {
      button.addEventListener("click", function () {
        if (button.getAttribute("aria-pressed") === "true") return;
        var sample = samples[button.getAttribute("data-sample")];
        if (!sample) return;
        sampleButtons.forEach(function (b) { b.setAttribute("aria-pressed", String(b === button)); });
        beforeSample.textContent = sample[0];
        afterSample.textContent = sample[1];
      });
    });
    document.querySelector(".transcript-actions").hidden = false;
  }

  var demoTabs = Array.from(document.querySelectorAll("[data-demo]"));
  if (demoTabs.length) {
    function showDemo(btn, scrollTab) {
      var key = btn.getAttribute("data-demo");
      var d = DEMOS[key];
      if (!d) return;
      document.getElementById("demo-panel").setAttribute("aria-labelledby", btn.id);
      demoTabs.forEach(function (t) {
        var on = t === btn;
        t.setAttribute("aria-selected", on ? "true" : "false");
        t.setAttribute("tabindex", on ? "0" : "-1");
      });
      var setTxt = function (id, v) { var el = document.getElementById(id); if (el) el.textContent = v; };
      setTxt("demo-in-label", d.inLabel);
      setTxt("demo-in-text", d.inText);
      setTxt("demo-out-label", d.outLabel);
      setTxt("demo-badge", d.badge);
      setTxt("demo-out-text", d.outText);
      setTxt("demo-meta", d.meta);
      if (scrollTab) btn.scrollIntoView({ block: "nearest", inline: "nearest" });
    }
    demoTabs.forEach(function (t) {
      t.addEventListener("click", function () { showDemo(t, true); });
    });
    setupArrowKeyNav(demoTabs, function (btn) { showDemo(btn, true); });
    showDemo(demoTabs[0], false);
  }

  var platTabs = Array.from(document.querySelectorAll("[data-plat]"));
  var platPanels = Array.from(document.querySelectorAll(".plat-panel"));
  if (platTabs.length) {
    function showPlat(btn) {
      var target = btn.getAttribute("data-plat");
      platTabs.forEach(function (t) {
        var on = t === btn;
        t.setAttribute("aria-selected", on ? "true" : "false");
        t.setAttribute("tabindex", on ? "0" : "-1");
      });
      platPanels.forEach(function (p) {
        var match = p.id === "panel-" + target;
        p.hidden = !match;
        if (match) p.setAttribute("tabindex", "0");
        else p.removeAttribute("tabindex");
      });
    }
    platTabs.forEach(function (t) {
      t.addEventListener("click", function () { showPlat(t); });
    });
    setupArrowKeyNav(platTabs, showPlat);
    showPlat(platTabs[0]);
  }
})();
