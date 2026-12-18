//! User settings, stored as JSON in the app config dir.

use humming_core::DictionaryEntry;
pub use humming_core::text_cleanup::{detect_app_profile, AppProfile};
use serde::{Deserialize, Serialize};
use std::path::Path;

fn apps_match(apps: &[String], app: Option<&str>) -> bool {
    let wanted: Vec<String> = apps.iter().map(|a| a.trim().to_lowercase()).filter(|a| !a.is_empty()).collect();
    if wanted.is_empty() { return true; }
    app.map(|a| a.to_lowercase()).is_some_and(|a| wanted.iter().any(|w| a.contains(w.as_str()) || w.contains(a.as_str())))
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize, Default)]
#[serde(default)]
pub struct VocabEntry { pub spoken: String, pub written: String, pub apps: Vec<String> }

impl VocabEntry {
    pub fn applies_to(&self, app: Option<&str>) -> bool { apps_match(&self.apps, app) }
    pub fn to_core(&self) -> DictionaryEntry { DictionaryEntry { spoken: self.spoken.clone(), written: self.written.clone() } }
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize, Default)]
#[serde(default)]
pub struct ToneRule { pub apps: Vec<String>, pub tone: String, pub instructions: String }

impl ToneRule { pub fn applies_to(&self, app: Option<&str>) -> bool { apps_match(&self.apps, app) } }

pub const SCHEMA: u32 = 2;

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(default)]
pub struct Settings {
    pub hotkey: String, pub mode: String, pub model: String, pub clean_mode: bool, pub remove_fillers: bool,
    pub self_corrections: bool, pub voice_commands: bool, pub voice_edit: bool, pub format_lists: bool,
    pub accuracy_mode: bool, pub dictionary: Vec<VocabEntry>, pub quick_start: bool, pub insert_method: String,
    pub restore_clipboard: bool, pub paste_delay_ms: u64, pub trailing_space: bool, pub input_device: String,
    pub show_overlay: bool, pub launch_at_login: bool, pub history_enabled: bool, pub history_limit: usize,
    pub max_seconds: u32, pub auto_update: bool, pub command_hotkey: String, pub repaste_hotkey: String,
    pub stt_provider: String, pub llm_provider: String, pub llm_endpoint: String, pub llm_model: String,
    pub llm_api_key: String, pub llm_polish_dictation: bool, pub tone_rules: Vec<ToneRule>,
    pub meeting_device: String, pub meeting_system_device: String, pub whisper_mode: bool, pub live_preview: bool,
    pub local_api_enabled: bool, pub local_api_port: u16, pub local_api_token: String, pub dev_vocab_pack: bool,
    pub vocab_fuzzy_threshold: f32, pub noise_suppression: bool, pub model_unload_mins: u32, pub audio_feedback: bool,
    pub auto_app_profiles: bool, #[serde(default)] pub schema: u32,
}

impl Default for Settings {
    fn default() -> Self {
        Self {
            hotkey: "CommandOrControl+Shift+Space".into(), mode: "hold".into(), model: "fast".into(),
            clean_mode: true, remove_fillers: true, self_corrections: true, voice_commands: true,
            voice_edit: true, format_lists: true, accuracy_mode: false, dictionary: Vec::new(),
            quick_start: true, insert_method: "paste".into(), restore_clipboard: true, paste_delay_ms: 150,
            trailing_space: true, input_device: String::new(), show_overlay: true, launch_at_login: false,
            history_enabled: true, history_limit: 500, max_seconds: 0, auto_update: true,
            command_hotkey: "CommandOrControl+Shift+E".into(), repaste_hotkey: "CommandOrControl+Shift+V".into(),
            stt_provider: "cpu".into(), llm_provider: "off".into(), llm_endpoint: String::new(),
            llm_model: String::new(), llm_api_key: String::new(), llm_polish_dictation: false,
            tone_rules: Vec::new(), meeting_device: String::new(), meeting_system_device: String::new(),
            whisper_mode: false, live_preview: true, local_api_enabled: false, local_api_port: 17831,
            local_api_token: String::new(), dev_vocab_pack: true, vocab_fuzzy_threshold: 0.25,
            noise_suppression: false, model_unload_mins: 15, audio_feedback: false, auto_app_profiles: false, schema: SCHEMA,
        }
    }
}

impl Settings {
    pub fn load(path: &Path) -> Self {
        std::fs::read_to_string(path).ok().and_then(|s| serde_json::from_str::<Settings>(&s).ok()).map(Settings::sanitized).unwrap_or_default()
    }

    pub fn save(&self, path: &Path) -> Result<(), String> {
        if let Some(dir) = path.parent() { std::fs::create_dir_all(dir).map_err(|e| e.to_string())?; }
        let tmp = path.with_extension("json.tmp");
        std::fs::write(&tmp, serde_json::to_string_pretty(self).map_err(|e| e.to_string())?).map_err(|e| e.to_string())?;
        std::fs::rename(&tmp, path).map_err(|e| e.to_string())
    }

    pub fn sanitized(mut self) -> Self {
        let d = Settings::default();
        if self.hotkey.trim().is_empty() { self.hotkey = d.hotkey; }
        if !matches!(self.mode.as_str(), "hold" | "toggle" | "smart") { self.mode = d.mode; }
        if crate::models::find(&self.model).is_none() { self.model = d.model; }
        if !matches!(self.insert_method.as_str(), "paste" | "type") { self.insert_method = d.insert_method; }
        self.paste_delay_ms = self.paste_delay_ms.clamp(20, 2000);
        self.history_limit = self.history_limit.clamp(10, 5000);
        if self.schema < SCHEMA { if self.max_seconds == 300 { self.max_seconds = 0; } self.schema = SCHEMA; }
        if self.max_seconds != 0 { self.max_seconds = self.max_seconds.clamp(10, 86_400); }
        self.dictionary.retain(|e| !e.written.trim().is_empty());
        for e in &mut self.dictionary { e.apps.retain(|a| !a.trim().is_empty()); }
        if !matches!(self.llm_provider.as_str(), "off" | "ollama" | "openai" | "anthropic" | "gemini") { self.llm_provider = "off".into(); }
        if !matches!(self.stt_provider.as_str(), "cpu" | "auto" | "coreml" | "cuda" | "directml") { self.stt_provider = "cpu".into(); }
        for r in &mut self.tone_rules { r.apps.retain(|a| !a.trim().is_empty()); if r.tone.trim().is_empty() { r.tone = "default".into(); } }
        if self.local_api_port < 1024 { self.local_api_port = 17831; }
        self.vocab_fuzzy_threshold = if self.vocab_fuzzy_threshold.is_finite() { self.vocab_fuzzy_threshold.clamp(0.0, 0.5) } else { d.vocab_fuzzy_threshold };
        if self.model_unload_mins != 0 { self.model_unload_mins = self.model_unload_mins.clamp(1, 1440); }
        self
    }

    pub fn resolve_app_profile(&self, app: Option<&str>) -> AppProfile {
        let rule = self.tone_rules.iter().find(|r| !r.apps.is_empty() && r.applies_to(app)).or_else(|| self.tone_rules.iter().find(|r| r.apps.is_empty()));
        if let Some(r) = rule {
            match r.tone.trim().to_lowercase().as_str() {
                "code" => return AppProfile::Code,
                "terminal" => return AppProfile::Terminal,
                "casual" | "chat" => return AppProfile::Chat,
                "formal" | "email" => return AppProfile::Formal,
                _ => {}
            }
        }
        detect_app_profile(app)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test] fn defaults_survive_a_round_trip() {
        let s = Settings::default();
        assert_eq!(serde_json::from_str::<Settings>(&serde_json::to_string(&s).unwrap()).unwrap(), s);
    }
    #[test] fn missing_and_bad_fields_fall_back() {
        let s = serde_json::from_str::<Settings>(r#"{"mode":"sideways","paste_delay_ms":0}"#).unwrap().sanitized();
        assert_eq!((s.mode.as_str(), s.paste_delay_ms, s.hotkey.as_str()), ("hold", 20, Settings::default().hotkey.as_str()));
    }
    #[test] fn auto_update_is_on_by_default_and_for_old_settings_files() {
        assert!(Settings::default().auto_update && serde_json::from_str::<Settings>(r#"{"mode":"toggle"}"#).unwrap().auto_update);
        assert!(!serde_json::from_str::<Settings>(r#"{"auto_update":false}"#).unwrap().auto_update);
    }
    #[test] fn no_recording_cap_by_default() {
        assert_eq!((Settings::default().max_seconds, serde_json::from_str::<Settings>(r#"{"mode":"toggle"}"#).unwrap().sanitized().max_seconds), (0, 0));
    }
    #[test] fn old_300_second_default_is_migrated_to_no_cap() {
        let s: Settings = serde_json::from_str(r#"{"max_seconds":300}"#).unwrap();
        assert_eq!(s.schema, 0);
        let s = s.sanitized();
        assert_eq!((s.max_seconds, s.schema), (0, SCHEMA));
        let dir = std::env::temp_dir().join(format!("humming-settings-test-old-{}", std::process::id()));
        let path = dir.join("settings.json");
        std::fs::create_dir_all(&dir).unwrap();
        std::fs::write(&path, r#"{"max_seconds":300}"#).unwrap();
        assert_eq!(Settings::load(&path).max_seconds, 0);
        let _ = std::fs::remove_dir_all(&dir);
    }
    #[test] fn v2_1_commercial_defaults_and_sanitization() {
        let s: Settings = serde_json::from_str("{}").unwrap();
        assert!(s.dev_vocab_pack && (s.vocab_fuzzy_threshold - 0.25).abs() < 1e-6 && !s.noise_suppression && s.model_unload_mins == 15 && !s.audio_feedback);
        let bad = Settings { vocab_fuzzy_threshold: 9.0, model_unload_mins: 9999, ..Settings::default() }.sanitized();
        assert!((bad.vocab_fuzzy_threshold - 0.5).abs() < 1e-6 && bad.model_unload_mins == 1440);
        let nan = Settings { vocab_fuzzy_threshold: f32::NAN, model_unload_mins: 0, ..Settings::default() }.sanitized();
        assert!((nan.vocab_fuzzy_threshold - 0.25).abs() < 1e-6 && nan.model_unload_mins == 0);
    }
    #[test] fn a_chosen_300_second_cap_survives_save_and_load() {
        let s = Settings { max_seconds: 300, ..Settings::default() }.sanitized();
        let dir = std::env::temp_dir().join(format!("humming-settings-test-new-{}", std::process::id()));
        let path = dir.join("settings.json");
        s.save(&path).unwrap();
        let loaded = Settings::load(&path);
        assert_eq!((s.max_seconds, loaded.max_seconds, loaded.schema), (300, 300, SCHEMA));
        loaded.save(&path).unwrap();
        assert_eq!(Settings::load(&path).max_seconds, 300);
        let _ = std::fs::remove_dir_all(&dir);
    }
    #[test] fn a_set_cap_is_clamped_to_10_seconds_through_24_hours() {
        let cap = |n: u32| Settings { max_seconds: n, ..Settings::default() }.sanitized().max_seconds;
        assert_eq!((cap(1), cap(10), cap(60), cap(300), cap(86_400), cap(100_000)), (10, 10, 60, 300, 86_400, 86_400));
    }
    #[test] fn old_dictionary_entries_load_as_every_app() {
        let s: Settings = serde_json::from_str(r#"{"dictionary":[{"spoken":"hum ing","written":"Humming"}]}"#).unwrap();
        assert!(s.dictionary[0].apps.is_empty() && s.dictionary[0].applies_to(None) && s.dictionary[0].applies_to(Some("Slack")));
    }
    #[test] fn per_app_entries_match_the_focused_app() {
        let e = VocabEntry { spoken: "k eight s".into(), written: "k8s".into(), apps: vec!["Code".into(), " slack ".into()] };
        assert!(e.applies_to(Some("Code")) && e.applies_to(Some("Slack")) && e.applies_to(Some("slack.exe")) && !e.applies_to(Some("Outlook")) && !e.applies_to(None));
    }
    #[test] fn v19_json_gets_v2_defaults() {
        let s: Settings = serde_json::from_str::<Settings>(r#"{"model":"fast","schema":2}"#).unwrap().sanitized();
        assert!(!s.whisper_mode && s.live_preview && s.meeting_system_device.is_empty() && !s.auto_app_profiles);
    }
    #[test] fn resolve_app_profile_honors_tone_rules_and_defaults() {
        let mut s = Settings::default();
        assert_eq!((s.resolve_app_profile(Some("VS Code")), s.resolve_app_profile(Some("Terminal")), s.resolve_app_profile(Some("Slack")), s.resolve_app_profile(Some("Outlook"))),
            (AppProfile::Code, AppProfile::Terminal, AppProfile::Chat, AppProfile::Formal));
        s.tone_rules.push(ToneRule { apps: vec!["Slack".into()], tone: "formal".into(), instructions: String::new() });
        assert_eq!(s.resolve_app_profile(Some("Slack")), AppProfile::Formal);
    }
    #[test] fn smart_trigger_mode_survives_sanitization() {
        assert_eq!((Settings::default().mode.as_str(), serde_json::from_str::<Settings>(r#"{"mode":"smart"}"#).unwrap().sanitized().mode.as_str()), ("hold", "smart"));
    }
}
