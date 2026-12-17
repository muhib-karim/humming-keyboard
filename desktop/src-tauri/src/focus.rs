//! The name of the app that has keyboard focus, for per-app dictionary entries (1.5). Best effort: `None` when the
//! platform will not say (a pure Wayland session, a sandbox); per-app entries are then skipped and global ones apply.

use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Mutex, OnceLock, TryLockError};

/// A selection probe can temporarily use the global clipboard and send a Copy shortcut.
/// Never make the hotkey/event thread wait on one.
#[derive(Default)]
pub struct SelectionGate(Mutex<()>);

impl SelectionGate {
    pub fn check_idle(&self) -> Result<(), &'static str> {
        match self.0.try_lock() {
            Ok(_) => Ok(()),
            Err(TryLockError::WouldBlock) => Err("Still reading the previous text selection. Try again."),
            Err(TryLockError::Poisoned(_)) => Err("The text selection service is unavailable."),
        }
    }
}

/// Native observations from one recording. A delayed probe owns only that recording's
/// context; preview, final cleanup and Command Mode never read another capture's.
#[derive(Default)]
pub struct CaptureContext {
    app: OnceLock<Option<String>>,
    title: OnceLock<Option<String>>,
    selection: Mutex<Option<String>>,
    selection_retired: AtomicBool,
}

impl CaptureContext {
    pub fn observe_app(&self, observation: Option<String>) {
        let _ = self.app.set(observation);
    }

    pub fn app_observation(&self) -> Option<&Option<String>> {
        self.app.get()
    }

    pub fn app_name(&self) -> Option<&str> {
        self.app.get().and_then(Option::as_deref)
    }

    pub fn observe_title(&self, observation: Option<String>) {
        let _ = self.title.set(observation);
    }

    pub fn window_title(&self) -> Option<&str> {
        self.title.get().and_then(Option::as_deref)
    }

    // Only the worker holds the global lease and per-capture lock during the read.
    pub fn probe_selection(&self, gate: &SelectionGate, grab: impl FnOnce() -> Option<String>) {
        let Ok(_lease) = gate.0.try_lock() else { return };
        let Ok(mut selection) = self.selection.lock() else { return };
        if !self.selection_retired.load(Ordering::Acquire) {
            *selection = grab();
        }
    }

    // A read already admitted with the lease can finish; further probes cannot start a read.
    pub fn retire_selection(&self) {
        self.selection_retired.store(true, Ordering::Release);
    }

    // May wait on the already-running probe for this recording. Caller is the background decoder.
    pub fn selection(&self) -> Option<String> {
        self.selection.lock().ok().and_then(|selection| selection.clone())
    }
}

#[derive(Debug, PartialEq, Eq)]
pub enum DeliveryFailure {
    Withheld(&'static str),
    Transport(String),
}

impl DeliveryFailure {
    pub fn message(self) -> String {
        match self {
            Self::Withheld(reason) => format!("Nothing was inserted: {reason}."),
            Self::Transport(err) => format!("{err}. Couldn't confirm insertion. Check the target app before trying again."),
        }
    }
}

/// App names are hints, not editor identity or a receipt. The app could switch
/// after the last check, or two fields/windows could belong to the same app.
pub fn ordinary_delivery(
    origin: Option<&Option<String>>, current: Option<&str>, send: impl FnOnce() -> Result<(), String>,
) -> Result<(), DeliveryFailure> {
    match (origin.map(|app| app.as_deref()), current) {
        (None, _) => Err(DeliveryFailure::Withheld("the starting app wasn't checked in time")),
        (Some(Some(a)), Some(b)) if a != b => Err(DeliveryFailure::Withheld("you switched apps")),
        (Some(Some(_)), None) | (Some(None), Some(_)) =>
            Err(DeliveryFailure::Withheld("the starting app could not be confirmed")),
        // Two unavailable observations do not identify why. Keep the prior best-effort
        // transport (including pure Wayland); this never attests to the target.
        _ => send().map_err(DeliveryFailure::Transport),
    }
}

#[cfg(target_os = "windows")]
pub fn focused_app() -> Option<String> {
    use windows_sys::Win32::Foundation::CloseHandle;
    use windows_sys::Win32::System::Threading::{
        OpenProcess, QueryFullProcessImageNameW, PROCESS_NAME_WIN32, PROCESS_QUERY_LIMITED_INFORMATION,
    };
    use windows_sys::Win32::UI::WindowsAndMessaging::{GetForegroundWindow, GetWindowThreadProcessId};
    unsafe {
        let hwnd = GetForegroundWindow();
        if hwnd.is_null() {
            return None;
        }
        let mut pid = 0u32;
        GetWindowThreadProcessId(hwnd, &mut pid);
        if pid == 0 {
            return None;
        }
        let h = OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION, 0, pid);
        if h.is_null() {
            return None;
        }
        let mut buf = [0u16; 1024];
        let mut len = buf.len() as u32;
        let ok = QueryFullProcessImageNameW(h, PROCESS_NAME_WIN32, buf.as_mut_ptr(), &mut len);
        CloseHandle(h);
        if ok == 0 {
            return None;
        }
        let path = String::from_utf16_lossy(&buf[..len as usize]);
        std::path::Path::new(&path).file_stem().map(|s| s.to_string_lossy().into_owned())
    }
}

#[cfg(target_os = "macos")]
pub fn focused_app() -> Option<String> {
    // lsappinfo ships with macOS and needs no Automation or Accessibility permission.
    let asn = run("lsappinfo", &["front"])?;
    let info = run("lsappinfo", &["info", "-only", "name", asn.trim()])?;
    parse_lsappinfo_name(&info)
}

#[cfg(all(unix, not(target_os = "macos")))]
pub fn focused_app() -> Option<String> {
    // Wayland does not expose a reliable foreground-app identity. On X11/XWayland
    // some distro versions of xdotool lack the otherwise equivalent class command.
    if let Some(class) = run("xdotool", &["getactivewindow", "getwindowclassname"]) {
        let class = class.trim();
        if !class.is_empty() && class != "(null)" {
            return Some(class.to_owned());
        }
    }
    let active = run("xdotool", &["getactivewindow"])?;
    let id = parse_x11_window_id(&active)?.to_string();
    parse_xprop_class(&run("xprop", &["-id", &id, "-notype", "WM_CLASS"])?)
}

#[cfg(any(test, all(unix, not(target_os = "macos"))))]
fn parse_x11_window_id(raw: &str) -> Option<u32> {
    let raw = raw.trim();
    if raw.is_empty() || !raw.bytes().all(|b| b.is_ascii_digit()) {
        return None;
    }
    raw.parse().ok().filter(|id| *id != 0)
}

#[cfg(any(test, all(unix, not(target_os = "macos"))))]
fn parse_xprop_class(value: &str) -> Option<String> {
    // X11 WM_CLASS is an instance plus its application class. Fail closed on
    // malformed or escaped data rather than guessing an editor identity.
    let (instance, class) = value.trim().strip_prefix("WM_CLASS = \"")?.rsplit_once("\", \"")?;
    let class = class.strip_suffix('"')?;
    (!class.is_empty() && !instance.contains(['"', '\\']) && !class.contains(['"', '\\']))
        .then(|| class.to_owned())
}

/// Normalizes and caps a window title before sending it as optional AI context.
pub fn clean_window_title(raw: &str) -> Option<String> {
    let collapsed = raw.split_whitespace().collect::<Vec<_>>().join(" ");
    let trimmed = collapsed.trim();
    if trimmed.is_empty() {
        return None;
    }
    Some(trimmed.chars().take(120).collect())
}

#[cfg(target_os = "windows")]
pub fn focused_window_title() -> Option<String> {
    use windows_sys::Win32::UI::WindowsAndMessaging::{GetForegroundWindow, GetWindowTextW};
    unsafe {
        let hwnd = GetForegroundWindow();
        if hwnd.is_null() {
            return None;
        }
        let mut buf = [0u16; 512];
        let len = GetWindowTextW(hwnd, buf.as_mut_ptr(), buf.len() as i32);
        if len <= 0 {
            return None;
        }
        clean_window_title(&String::from_utf16_lossy(&buf[..len as usize]))
    }
}

#[cfg(target_os = "macos")]
pub fn focused_window_title() -> Option<String> {
    None
}

#[cfg(all(unix, not(target_os = "macos")))]
pub fn focused_window_title() -> Option<String> {
    let title = run("xdotool", &["getactivewindow", "getwindowname"])?;
    clean_window_title(&title)
}

#[cfg(unix)]
fn run(cmd: &str, args: &[&str]) -> Option<String> {
    let out = std::process::Command::new(cmd).args(args).output().ok()?;
    out.status.success().then(|| String::from_utf8_lossy(&out.stdout).into_owned())
}

/// `"LSDisplayName"="Slack"` -> `Slack`.
#[allow(dead_code)]
pub fn parse_lsappinfo_name(s: &str) -> Option<String> {
    let v = s.split('=').nth(1)?.trim().trim_matches('"').trim();
    (!v.is_empty()).then(|| v.to_string())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn changed_missing_or_pending_target_never_touches_clipboard_or_keyboard() {
        let a = Some(String::from("Editor A"));
        for (origin, current) in [
            (Some(&a), Some("Editor B")), (Some(&a), None),
            (Some(&None), Some("Editor B")), (None, Some("Editor A")), (None, None),
        ] {
            let result = ordinary_delivery(origin, current, || panic!("unexpected transport call"));
            assert!(matches!(result, Err(DeliveryFailure::Withheld(_))));
        }
    }

    #[test]
    fn unchanged_or_consistently_unavailable_focus_preserves_user_transport() {
        let a = Some(String::from("Editor A"));
        for (origin, current) in [(Some(&a), Some("Editor A")), (Some(&None), None)] {
            let mut calls = 0;
            let result = ordinary_delivery(origin, current, || { calls += 1; Ok(()) });
            assert_eq!(result, Ok(()));
            assert_eq!(calls, 1);
        }
    }

    #[test]
    fn an_attempted_transport_is_not_reported_as_a_withheld_insertion() {
        let a = Some(String::from("Editor A"));
        let error = ordinary_delivery(Some(&a), Some("Editor A"), || Err("keyboard unavailable".into())).unwrap_err();
        assert!(matches!(error, DeliveryFailure::Transport(_)));
        assert!(error.message().contains("Couldn't confirm insertion"));
    }

    #[test]
    fn late_context_belongs_only_to_its_original_recording() {
        use std::sync::{mpsc, Arc};
        let gate = Arc::new(SelectionGate::default());
        let old = Arc::new(CaptureContext::default());
        let worker = old.clone();
        let old_gate = gate.clone();
        let (finish_probe, wait) = mpsc::channel();
        let probe = std::thread::spawn(move || {
            wait.recv().unwrap();
            worker.observe_app(Some("Old App".into()));
            worker.observe_title(Some("Old private title".into()));
            worker.probe_selection(&old_gate, || panic!("retired session must not touch the clipboard"));
        });

        old.retire_selection();
        let next = CaptureContext::default();
        assert_eq!(next.app_observation(), None);
        next.observe_app(Some("New App".into()));
        next.observe_title(Some("New title".into()));
        next.probe_selection(&gate, || Some("New selection".into()));
        finish_probe.send(()).unwrap();
        probe.join().unwrap();

        assert_eq!(old.app_name(), Some("Old App"));
        assert_eq!(old.window_title(), Some("Old private title"));
        assert_eq!(old.selection(), None);
        assert_eq!(next.app_name(), Some("New App"));
        assert_eq!(next.window_title(), Some("New title"));
        assert_eq!(next.selection().as_deref(), Some("New selection"));
    }

    #[test]
    fn clipboard_lease_excludes_new_capture_without_blocking_retirement() {
        use std::sync::{mpsc, Arc};
        use std::time::Duration;

        let gate = Arc::new(SelectionGate::default());
        let old = Arc::new(CaptureContext::default());
        let (grabbing, entered) = mpsc::channel();
        let (finish, finish_signal) = mpsc::channel();
        let worker = old.clone();
        let worker_gate = gate.clone();
        let probe = std::thread::spawn(move || {
            worker.probe_selection(&worker_gate, || {
                grabbing.send(()).unwrap();
                finish_signal.recv_timeout(Duration::from_secs(5)).unwrap();
                Some("Old selection".into())
            });
        });
        entered.recv_timeout(Duration::from_secs(5)).unwrap();
        // UI retirement and start admission both return while this worker is held.
        old.retire_selection();
        assert!(gate.check_idle().is_err());
        let next = CaptureContext::default();
        next.probe_selection(&gate, || panic!("another capture owns the clipboard lease"));
        finish.send(()).unwrap();
        probe.join().unwrap();
        assert!(gate.check_idle().is_ok());
        old.probe_selection(&gate, || panic!("retired recording must not restart"));
        next.probe_selection(&gate, || Some("New selection".into()));
        assert_eq!(old.selection().as_deref(), Some("Old selection"));
        assert_eq!(next.selection().as_deref(), Some("New selection"));
    }

    #[test]
    fn unavailable_focus_is_distinct_from_a_pending_probe() {
        let ctx = CaptureContext::default();
        assert_eq!(ctx.app_observation(), None);
        ctx.observe_app(None);
        assert_eq!(ctx.app_observation(), Some(&None));
    }

    #[test]
    fn xprop_fallback_passes_only_one_positive_decimal_xid() {
        assert_eq!(parse_x11_window_id(" 025165825\n"), Some(25165825));
        for rejected in ["", "0", "-id", "+1", "0x123", "24\n32", "4294967296"] {
            assert_eq!(parse_x11_window_id(rejected), None, "{rejected:?}");
        }
    }

    #[test]
    fn xprop_fallback_extracts_the_application_class_not_its_instance() {
        assert_eq!(parse_xprop_class("WM_CLASS = \"editor-a\", \"HummingQAA\"\n").as_deref(), Some("HummingQAA"));
        for rejected in ["WM_CLASS: not found.", "WM_CLASS = \"editor-a\", \"\"", "WM_CLASS = broken\", \"SomeApp\""] {
            assert_eq!(parse_xprop_class(rejected), None, "{rejected:?}");
        }
    }

    #[test]
    fn parses_lsappinfo_output() {
        assert_eq!(parse_lsappinfo_name("\"LSDisplayName\"=\"Slack\"\n").as_deref(), Some("Slack"));
        assert_eq!(parse_lsappinfo_name("").as_deref(), None);
    }

    #[test]
    fn cleans_and_caps_window_title() {
        assert_eq!(clean_window_title("  PR #31   - Visual Studio Code  ").as_deref(), Some("PR #31 - Visual Studio Code"));
        assert_eq!(clean_window_title("   \n\t "), None);
        let long = "a".repeat(200);
        assert_eq!(clean_window_title(&long).unwrap().chars().count(), 120);
    }
}
