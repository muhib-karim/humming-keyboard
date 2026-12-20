
// Screenshots of the desktop app's own interface (desktop/dist, the exact UI the Tauri window loads), with the
// native side answered by fixed sample data through Tauri's IPC entry point. Run by .github/workflows/screens.yml.
import { chromium } from "playwright";
import { createServer } from "node:http";
import { readFile } from "node:fs/promises";
import { extname, join } from "node:path";

const DIST = process.argv[2] ?? "desktop/dist";
const OUT = process.argv[3] ?? "screens";
const TYPES = { ".html": "text/html", ".js": "text/javascript", ".css": "text/css", ".svg": "image/svg+xml", ".png": "image/png" };
const server = createServer(async (req, res) => {
  const p = join(DIST, decodeURIComponent(new URL(req.url, "http://x").pathname).replace(/\/$/, "/index.html"));
  try { res.writeHead(200, { "content-type": TYPES[extname(p)] ?? "application/octet-stream" }); res.end(await readFile(p)); }
  catch { res.writeHead(404); res.end(); }
}).listen(4173);

const mock = () => {
  const now = Date.now();
  const settings = {
    hotkey: "CommandOrControl+Shift+Space", command_hotkey: "CommandOrControl+Shift+E", repaste_hotkey: "CommandOrControl+Shift+V", stt_provider: "auto", mode: "smart", model: "fast",
    clean_mode: true, remove_fillers: true, self_corrections: true, voice_commands: true, voice_edit: true,
    format_lists: true, accuracy_mode: true,
    dictionary: [{ spoken: "hum ming", written: "Humming", apps: [] }, { spoken: "", written: "Okonkwo", apps: [] }, { spoken: "", written: "GitHub", apps: ["Code"] }],
    tone_rules: [{ apps: ["Slack", "Discord"], tone: "casual", instructions: "" }, { apps: ["Mail", "Outlook"], tone: "email", instructions: "Keep sign-offs concise" }],
    insert_method: "paste", restore_clipboard: true, paste_delay_ms: 150, trailing_space: true, input_device: "", meeting_device: "", meeting_system_device: "PipeWire System Monitor (Loopback)",
    whisper_mode: false, live_preview: true, show_overlay: true, launch_at_login: false, history_enabled: true, history_limit: 500, max_seconds: 0, auto_update: true,
    llm_provider: "ollama", llm_endpoint: "", llm_model: "llama3.2:3b", llm_api_key: "", llm_polish_dictation: false,
    local_api_enabled: true, local_api_port: 17831, local_api_token: "demo-token",
    dev_vocab_pack: true, vocab_fuzzy_threshold: 0.25, noise_suppression: false, model_unload_mins: 15, audio_feedback: false,
    auto_app_profiles: true,
    schema: 2,
  };
  const meetings = [
    {
      id: 1, title: "Q4 Release & Launch Sync", started_ms: now - 1800e3, ended_ms: now - 300e3,
      notes: "- Confirm Android ICU regex fix landed\n- Ship dual-track Meeting Notepad & built-in MCP\n- Verify GitHub Pages deploy",
      template: "summary",
      summary: "# Q4 Release & Launch Sync\n\n## Executive Summary\nTeam aligned on shipping v2.1 with offline Command Mode, dual-track botless Meeting Notepad, built-in local MCP server, Whisper Mode, and live overlay draft preview.\n\n## Action Items\n- [00:14 · You] Verify Android 14 emulator smoke test passes on CI.\n- [00:38 · Remote] Publish updated GitHub Pages homepage with verified installer sizes.",
      segments: [
        { ts_ms: now - 1786e3, elapsed_s: 14, speaker: "You", text: "We need to verify the Android 14 emulator smoke test passes before cutting the tag." },
        { ts_ms: now - 1762e3, elapsed_s: 38, speaker: "Remote", text: "I will publish the updated homepage with the live binary size comparison against cloud dictation suites." },
        { ts_ms: now - 1730e3, elapsed_s: 70, speaker: "You", text: "Everything runs locally on Parakeet and MCP queries stay on loopback 127.0.0.1." },
      ],
    },
  ];
  const history = [
    ["Please send the quarterly report to the whole team by Friday afternoon.", 4.8, 0.21],
    ["Meet at 4pm on Thursday in the small room, and bring the printed slides.", 5.6, 0.24],
    ["Thanks for the quick turnaround. The new build fixes the crash on start-up.", 5.1, 0.22],
    ["Reminder: book the train for the 9th and ask Okonkwo about the venue.", 4.2, 0.19],
    ["Humming types what I say in any app, and nothing leaves this computer.", 4.4, 0.2],
  ].map(([text, a, l], i) => ({ id: 5 - i, ts: now - i * 3600e3 - 600e3, text, raw: text, audio_ms: a * 1000, latency_ms: l * 1000, model: "fast", inserted: true }));
  let status = { state: "ready", message: "" };
  const cbs = {};
  const emit = (event, payload) => (cbs[event] ?? []).forEach((f) => f({ event, id: 0, payload }));
  window.__demo = { emit };
  const handlers = {
    get_settings: () => settings,
    save_settings: (a) => Object.assign(settings, a.settings),
    get_status: () => status,
    update_status: () => ({ state: "up_to_date", current: "3.4.3", latest: null, notes: null, message: "Humming is up to date", done: 0, total: 0, last_checked: 1790000000, can_install: true }),
    check_for_updates: () => ({ state: "up_to_date", current: "3.4.3", latest: null, notes: null, message: "Humming is up to date", done: 0, total: 0, last_checked: 1790000000, can_install: true }),
    app_info: () => ({ version: "3.4.3", os: "linux", arch: "x86_64", provider: "auto", models_dir: "~/.local/share/humming/models", history_file: "~/.local/share/humming/history.json" }),
    get_usage_stats: () => ({ total_dictations: 142, total_words: 8420, total_audio_ms: 3560000, avg_wpm: 142, time_saved_secs: 9070, median_latency_ms: 215 }),
    list_models: () => [
      { id: "fast", label: "Fast", blurb: "Parakeet 110M. Instant and very accurate.", download_bytes: 104337827, transfer_bytes: 104337827, disk_bytes: 126e6, ram_mb: 500, wer_pct: 2.7, recommended: false, downloaded: true, active: true },
      { id: "best", label: "Best", blurb: "Parakeet 0.6B. The most accurate; wants 8 GB of RAM or more.", download_bytes: 482440461, transfer_bytes: 661190513, disk_bytes: 640e6, ram_mb: 1300, wer_pct: 1.8, recommended: true, downloaded: false, active: false },
    ],
    list_input_devices: () => ["Built-in Microphone", "USB Headset", "PipeWire System Monitor (Loopback)"],
    list_loopback_devices: () => ["PipeWire System Monitor (Loopback)"],
    get_history: () => history,
    export_history_markdown: () => ["# Humming Dictation History", "", ...history.map((h) => `- **${new Date(h.ts).toISOString()}** (${(h.audio_ms / 1000).toFixed(1)}s): ${h.text}`)].join("\n"),
    export_history_json: () => JSON.stringify(history, null, 2),
    list_meetings: () => meetings,
    active_meeting_id: () => null,
    synthesize_meeting: () => meetings[0],
    export_meeting_markdown: () => meetings[0].summary,
    export_meeting_json: () => JSON.stringify(meetings[0], null, 2),
    catchup_meeting: () => "# Catch-up — Q4 Release & Launch Sync\nLast 10m (3 of 3 segments)\n\n## Key Decisions\n- Verify Android 14 emulator smoke test passes before cutting tag.\n\n## Open Questions\n- None in window.",
    suggest_meeting_title: () => "Q4 Release & Launch Sync",
    ask_meetings: () => "[Q4 Release & Launch Sync · 00:14] Verify the Android 14 emulator smoke test passes.",
    transliterate_bangla: () => "আমি বাংলায় গান গাই",
    autocorrect_suggest: () => ["Kubernetes"],
    test_llm: () => "This is a quick test of local AI polish.",
    regenerate_api_token: () => settings,
    preview_cleanup: () => "I was thinking we could meet at 4pm.",
    transcribe_wav_bytes: () => ({ text: "Sample WAV transcript cleaned locally.", raw: "um sample wav transcript cleaned locally", audio_ms: 2100, latency_ms: 145, model: "fast" }),
    test_start: () => { status = { state: "recording", message: "Listening. Click again to stop." }; emit("status", status); },
    stop_capture: () => { status = { state: "ready", message: "" }; emit("status", status); },
    cancel_capture: () => { status = { state: "ready", message: "" }; emit("status", status); },
    test_stop: () => {
      status = { state: "transcribing", message: "Transcribing on this computer..." }; emit("status", status);
      setTimeout(() => {
        status = { state: "ready", message: "" }; emit("status", status);
        emit("dictation", { entry: { id: 6, ts: Date.now(), text: "I was thinking we could meet at 4pm on Friday.", raw: "Um, so, I was, like, thinking we could meet at 3, no, 4pm on Friday", audio_ms: 4300, latency_ms: 230, model: "fast", inserted: false }, to_focused_app: false, error: null });
      }, 700);
    },
  };
  let next = 1;
  window.__TAURI_INTERNALS__ = {
    metadata: { currentWindow: { label: "main" }, currentWebview: { windowLabel: "main", label: "main" } },
    transformCallback: (cb) => { const id = next++; window[`_${id}`] = cb; return id; },
    convertFileSrc: (s) => s,
    invoke: async (cmd, args = {}) => {
      if (cmd === "plugin:event|listen") { (cbs[args.event] ??= []).push(window[`_${args.handler}`]); return next++; }
      if (cmd.startsWith("plugin:")) return null;
      const h = handlers[cmd];
      return h ? h(args) : null;
    },
  };
};

const browser = await chromium.launch();
const shoot = async (scheme, tab, file, extra) => {
  const page = await browser.newPage({ viewport: { width: 1100, height: 760 }, deviceScaleFactor: 1, colorScheme: scheme, userAgent: "Mozilla/5.0 (X11; Linux x86_64) Humming" });
  await page.addInitScript(mock);
  await page.goto("http://localhost:4173/index.html");
  await page.waitForTimeout(600);
  if (tab) { await page.click(`nav.side button[data-tab="${tab}"]`); await page.waitForTimeout(400); }
  if (extra) await extra(page);
  await page.screenshot({ path: `${OUT}/${file}.png` });
  await page.close();
};
await shoot("light", null, "desktop_home");
await shoot("dark", null, "desktop_home_dark");
await shoot("light", "meetings", "desktop_meetings");
await shoot("dark", "meetings", "desktop_meetings_dark");
await shoot("light", "history", "desktop_history");
await shoot("light", "dictionary", "desktop_dictionary", async (p) => {
  await p.fill("#clean-in", "Um, so, I was, like, thinking we could meet at 3, no, 4pm").catch(() => {});
  await p.click("#clean-btn").catch(() => {});
  await p.waitForTimeout(300);
});
await shoot("light", "settings", "desktop_settings");
await shoot("dark", "settings", "desktop_settings_dark");

// Walkthrough recording: Try it here -> talk -> stop -> clean text.
const ctx = await browser.newContext({ viewport: { width: 1100, height: 760 }, colorScheme: "light", recordVideo: { dir: `${OUT}/video`, size: { width: 1100, height: 760 } } });
const page = await ctx.newPage();
await page.addInitScript(mock);
await page.goto("http://localhost:4173/index.html");
await page.waitForTimeout(1200);
await page.locator("#try-btn").scrollIntoViewIfNeeded();
await page.waitForTimeout(800);
await page.click("#try-btn");
await page.waitForTimeout(2500);
await page.click("#try-btn");
await page.waitForTimeout(2200);
await page.click("details summary").catch(() => {});
await page.waitForTimeout(1800);
await ctx.close();
await browser.close();
server.close();
