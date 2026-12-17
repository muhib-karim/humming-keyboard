// Humming website client logic: same-origin release feed hydration + accessible tab switchers.
// Makes zero third-party network requests (only same-origin updates/latest.json and updates/android.json).
(function () {
  "use strict";
  var REPO = "https://github.com/muhib-karim/humming-keyboard/releases/download/";

  function json(url) {
    return fetch(url, { cache: "no-store" }).then(function (r) {
      if (!r.ok) throw new Error(url + " " + r.status);
      return r.json();
    });
  }

  function base(url) { return String(url || "").split("/").pop(); }

  function setReleaseLink(platform, file, tag) {
    var card = document.querySelector('.dl[data-platform="' + platform + '"]');
    if (!card || !file) return;
    var link = card.querySelector("[data-link]");
    var label = card.querySelector("[data-file]");
    if (link) link.href = REPO + "v" + tag + "/" + encodeURIComponent(file);
    if (label) {
      label.textContent = file;
      label.title = file;
    }
  }

  Promise.all([json("updates/latest.json"), json("updates/android.json")]).then(function (res) {
    var desk = res[0], android = res[1], p = desk.platforms || {}, v = desk.version;
    if (!v) return;
    setReleaseLink("android", android.apk, android.versionName || v);
    if (p["windows-x86_64-nsis"]) setReleaseLink("windows", base(p["windows-x86_64-nsis"].url), v);
    if (p["linux-x86_64-appimage"]) setReleaseLink("linux", base(p["linux-x86_64-appimage"].url), v);
    var app = p["darwin-aarch64-app"] && base(p["darwin-aarch64-app"].url);
    if (app) setReleaseLink("macos", app.replace(/\.app\.tar\.gz$/, ".dmg"), v);
    var ver = document.getElementById("dl-version");
    if (ver) ver.textContent = "Current release: v" + v + ".";
  }).catch(function () { /* keep static links to GitHub latest release */ });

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
      meta: "Removes fillers and stutters, applies self-corrections, and punctuates on-device across Android, iOS, and desktop."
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
      meta: "Recognizes both \"bullet point\" commands and natural \"first, ... second, ... third, ...\" sequences identically across platforms."
    },
    edit: {
      inLabel: "Existing text + voice command",
      inText: "In field: \"See you Tuesday at noon\"\nYou say: \"change Tuesday to Thursday\"",
      outLabel: "Edited in place",
      badge: "100% offline · 36 shared vectors",
      outText: "See you Thursday at noon",
      meta: "Whole-utterance guard prevents ordinary dictation like \"change the oil to synthetic\" from triggering edits."
    },
    command: {
      inLabel: "Selected text + Ctrl/Cmd+Shift+E",
      inText: "Selected: \"hey can we move the call to next week maybe?\"\nYou say: \"make it polite for email\"",
      outLabel: "Rewritten right over selection",
      badge: "Local Ollama or BYOK · Command Mode",
      outText: "Could we reschedule our call to next week? Please let me know what times work best for you.",
      meta: "Supports offline local Ollama or optional BYOK API keys — audio never leaves your device."
    },
    meetings: {
      inLabel: "Dual-track mic + system audio + notes",
      inText: "Notes: \"- confirm WASAPI loopback\"\n[00:14 · You]: \"Does WASAPI capture remote speakers without a bot?\"\n[00:26 · Remote]: \"Yes, send the release notes by Friday.\"",
      outLabel: "Synthesized Markdown + speaker citations",
      badge: "100% offline · Dual-track · No call bot",
      outText: "## Action Items\n- [00:26 · Remote] Send the release notes by Friday.\n- [00:14 · You] Confirm WASAPI loopback capture & tag release.",
      meta: "Records mic [You] alongside system audio [Remote] on Windows WASAPI or Unix/Mac loopback monitors."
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
      badge: "100% offline · Whisper Mode + Sinc DSP",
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

  var demoTabs = Array.from(document.querySelectorAll("[data-demo]"));
  if (demoTabs.length) {
    function showDemo(btn, scrollTab) {
      var key = btn.getAttribute("data-demo");
      var d = DEMOS[key];
      if (!d) return;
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
