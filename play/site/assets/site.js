// Humming website client logic: same-origin release feeds and a scripted example.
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

  var sampleButtons = Array.from(document.querySelectorAll("[data-sample]"));
  if (sampleButtons.length) {
    // Static examples: these controls never request microphone access or send data.
    var samples = {
      clean: ["“Um, let’s meet at 3, no wait, 4pm.”", "Let’s meet at 4pm.", "With Clean mode"],
      list: ["“Groceries, bullet point eggs, bullet point oat milk.”", "Groceries:\n• Eggs\n• Oat milk", "As a list"],
      edit: ["In the draft: “See you Tuesday.”\nSay: “Change Tuesday to Thursday.”", "See you Thursday.", "With voice editing"]
    };
    var outputTitle = document.getElementById("sample-output-title");
    var beforeSample = document.getElementById("sample-before");
    var afterSample = document.getElementById("sample-after");
    sampleButtons.forEach(function (button) {
      button.addEventListener("click", function () {
        if (button.getAttribute("aria-pressed") === "true") return;
        var sample = samples[button.getAttribute("data-sample")];
        if (!sample) return;
        sampleButtons.forEach(function (b) { b.setAttribute("aria-pressed", String(b === button)); });
        outputTitle.textContent = sample[2];
        beforeSample.textContent = sample[0];
        afterSample.textContent = sample[1];
      });
    });
    document.querySelector(".transcript-actions").hidden = false;
  }

})();
